#!/usr/bin/env python3
"""Stage verified assets, recheck Validation, then publish the exact draft."""
import argparse
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import sys
from urllib.error import HTTPError, URLError
from urllib.parse import quote, urlencode, urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener


class PublicationError(Exception):
    def __init__(self, message, status=None):
        super().__init__(message)
        self.status = status


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def load_validation_gate():
    path = Path(__file__).with_name("check-release-validation.py")
    spec = importlib.util.spec_from_file_location("release_validation_gate", path)
    if spec is None or spec.loader is None:
        raise RuntimeError("Validation gate could not be loaded")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


validation_gate = load_validation_gate()


class GitHubApi:
    def __init__(self, token):
        self.token = token
        self.opener = build_opener(NoRedirect())

    def request(self, method, path, payload=None, upload=None, missing=False):
        host = "uploads.github.com" if upload is not None else "api.github.com"
        data = Path(upload).read_bytes() if upload is not None else (
            json.dumps(payload).encode() if payload is not None else None)
        request = Request("https://" + host + path, data=data, method=method, headers={
            "Accept": "application/vnd.github+json", "Authorization": "Bearer " + self.token,
            "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "magpie-mobile-release-publication",
            "Content-Type": "application/octet-stream" if upload is not None else "application/json",
        })
        try:
            with self.opener.open(request, timeout=120) as response:
                content = response.read(8 * 1024 * 1024 + 1)
            if len(content) > 8 * 1024 * 1024:
                raise PublicationError("GitHub API response exceeded the size limit")
            return json.loads(content) if content else None
        except HTTPError as error:
            if missing and method == "GET" and error.code == 404:
                return None
            raise PublicationError(f"GitHub API request failed (HTTP {error.code})", error.code) from None
        except (URLError, OSError, ValueError):
            raise PublicationError("GitHub API request or JSON decoding failed") from None

    def asset_text(self, path):
        if not re.fullmatch(r"/repos/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/releases/assets/[1-9][0-9]*", path):
            raise PublicationError("GitHub release asset API path is invalid")
        request = Request("https://api.github.com" + path, headers={
            "Accept": "application/octet-stream", "Authorization": "Bearer " + self.token,
            "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "magpie-mobile-release-publication",
        })
        try:
            try:
                response = self.opener.open(request, timeout=120)
            except HTTPError as error:
                if error.code not in (301, 302, 303, 307, 308):
                    raise
                location = error.headers.get("Location", "") if error.headers else ""
                error.close()
                target = urlsplit(location)
                if (target.scheme != "https" or target.hostname not in {
                        "release-assets.githubusercontent.com", "objects.githubusercontent.com",
                        "github-releases.githubusercontent.com"} or target.username is not None or
                        target.port not in (None, 443) or target.fragment):
                    raise PublicationError("GitHub release asset redirect is not a trusted HTTPS download")
                request = Request(location, headers={
                    "Accept": "application/octet-stream", "User-Agent": "magpie-mobile-release-publication",
                })
                response = self.opener.open(request, timeout=120)
            with response:
                content = response.read(64 * 1024 + 1)
            if len(content) > 64 * 1024:
                raise PublicationError("GitHub release build-info exceeded the size limit")
            return content.decode("utf-8")
        except HTTPError as error:
            raise PublicationError(f"GitHub release asset request failed (HTTP {error.code})", error.code) from None
        except (URLError, OSError, ValueError):
            raise PublicationError("GitHub release build-info could not be read") from None


class ValidationApi:
    def __init__(self, api):
        self.api = api

    def get(self, path, params=None):
        if params:
            path += "?" + urlencode(params)
        return self.api.request("GET", path)


def object_id(record):
    value = record.get("id") if isinstance(record, dict) else None
    if type(value) is not int or value <= 0:
        raise PublicationError("GitHub API returned an invalid object id")
    return value


def positive_validation_identity(value):
    if (not isinstance(value, tuple) or len(value) != 2 or
            any(type(item) is not int or item <= 0 for item in value)):
        raise PublicationError("Expected Validation run id and attempt are invalid")
    return value


def validation_url_identity(url, repository):
    pattern = (r"^https://github\.com/" + re.escape(repository) +
               r"/actions/runs/([1-9][0-9]*)/attempts/([1-9][0-9]*)$")
    match = re.fullmatch(pattern, url or "")
    if match is None:
        raise PublicationError("VALIDATION_URL is missing or does not identify this repository")
    return int(match.group(1)), int(match.group(2))


def version_key(value):
    match = re.fullmatch(r"v?([0-9]+)\.([0-9]+)\.([0-9]+)(?:[-+][0-9A-Za-z._-]*)?", value or "")
    return tuple(int(part) for part in match.groups()) if match else None


def build_info_fields(text, required):
    fields = {}
    for line in text.splitlines():
        key, separator, value = line.partition(":")
        if separator and key in required:
            if key in fields or not value.strip():
                raise PublicationError("Release build-info has duplicate or empty machine metadata")
            fields[key] = value.strip()
    if set(fields) != set(required):
        raise PublicationError("Release build-info is missing required machine metadata")
    return fields


def automatic_source_metadata(root, sha, version, expected):
    gradle = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
    code = re.findall(r"(?m)^[ \t]*versionCode[ \t]*=[ \t]*([0-9]+)[ \t]*(?://[^\r\n]*)?\r?$", gradle)
    name = re.findall(r'(?m)^[ \t]*versionName[ \t]*=[ \t]*"([^"\r\n]+)"[ \t]*(?://[^\r\n]*)?\r?$', gradle)
    if (len(code) != 1 or len(name) != 1 or
            len(re.findall(r"(?m)^[ \t]*versionCode[ \t]*=", gradle)) != 1 or
            len(re.findall(r"(?m)^[ \t]*versionName[ \t]*=", gradle)) != 1 or
            not 1 <= int(code[0]) <= 2_100_000_000):
        raise PublicationError("Automatic publication requires one literal Android versionCode and versionName")
    path = Path(__file__).with_name("read-upstream-lock.py")
    spec = importlib.util.spec_from_file_location("release_upstream_lock", path)
    if spec is None or spec.loader is None:
        raise PublicationError("Automatic publication could not load the upstream lock reader")
    reader = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(reader)
    try:
        lock = reader.load_lock(root / "upstream.lock.properties")
    except reader.LockError:
        raise PublicationError("Automatic publication requires a valid upstream lock") from None
    if name[0] != version or not version.endswith("-upstream-" + lock["tag"]):
        raise PublicationError("Automatic release versionName must match Gradle and end with the locked upstream tag")
    metadata = {
        "VersionName": name[0], "VersionCode": str(int(code[0])), "CoreVersion": lock["coreVersion"],
        "UpstreamTag": lock["tag"], "UpstreamRevision": lock["revision"], "Commit": sha,
        "Source": lock["repository"],
    }
    evidence = expected["build-info.txt"]["path"].read_bytes()
    actual = build_info_fields(evidence.decode("utf-8"), metadata)
    if actual != metadata:
        raise PublicationError("Automatic release build-info differs from Gradle, upstream lock or commit")
    if ("sha256:" + hashlib.sha256(evidence).hexdigest() != expected["build-info.txt"]["digest"] or
            len(evidence) != expected["build-info.txt"]["size"]):
        raise PublicationError("Automatic release build-info changed after artifact collection")
    return int(code[0])


def automatic_release_guard(api, repository, sha, version, expected, *,
                            base_branch, candidate_branch, prerelease=False, root=Path(".")):
    if type(prerelease) is not bool:
        raise PublicationError("prerelease must be true or false")

    def check(latest, *, already_public=False):
        base = "/repos/" + repository
        version_code = automatic_source_metadata(Path(root), sha, version, expected)
        if not already_public:
            if latest is None:
                raise PublicationError("Automatic publication requires an existing Latest release as its version baseline")
            if not prerelease:
                requested, previous = version_key(version), version_key(latest["tag_name"])
                if requested is None or previous is None or requested <= previous:
                    raise PublicationError("Automatic release version must be strictly newer than Latest")
            assets = [asset for asset in release_assets(api, base, object_id(latest))
                      if asset.get("name") == "build-info.txt"]
            if len(assets) != 1 or assets[0].get("state") != "uploaded":
                raise PublicationError("Latest must contain exactly one uploaded build-info.txt version baseline")
            evidence = api.asset_text(base + f"/releases/assets/{object_id(assets[0])}")
            previous_code = build_info_fields(evidence, {"VersionCode"})["VersionCode"]
            if not re.fullmatch(r"[1-9][0-9]*", previous_code) or not 1 <= int(previous_code) <= 2_100_000_000:
                raise PublicationError("Latest build-info has an invalid VersionCode")
            if version_code <= int(previous_code):
                raise PublicationError("Automatic release versionCode must be greater than Latest build-info VersionCode")
        for label, branch in (("maintenance", base_branch), ("candidate", candidate_branch)):
            if not isinstance(branch, str) or not branch:
                raise PublicationError(f"Automatic release {label} branch is missing")
            reference = api.request("GET", base + "/git/ref/heads/" + quote(branch, safe=""), missing=True)
            target = reference.get("object") if isinstance(reference, dict) else None
            if (not isinstance(reference, dict) or reference.get("ref") != "refs/heads/" + branch or
                    not isinstance(target, dict) or target.get("type") != "commit" or target.get("sha") != sha):
                raise PublicationError(f"Automatic release {label} branch no longer points to the candidate commit")

    return check


def current_latest(api, base):
    latest = api.request("GET", base + "/releases/latest", missing=True)
    if latest is None:
        return None
    if (not isinstance(latest, dict) or latest.get("draft") is not False or
            latest.get("prerelease") is not False or not isinstance(latest.get("tag_name"), str)):
        raise PublicationError("GitHub API returned an invalid Latest release")
    object_id(latest)
    return latest


def should_promote_latest(latest, version, tag, make_latest, prerelease=False):
    if prerelease:
        if make_latest is True:
            raise PublicationError("A prerelease cannot replace Latest")
        return False
    if make_latest is not None:
        if type(make_latest) is not bool:
            raise PublicationError("make_latest must be true or false")
        if make_latest is False and latest is None:
            raise PublicationError("Cannot preserve Latest because no current Latest exists")
        return make_latest
    if latest is None:
        return True
    if latest["tag_name"] == tag:
        return True
    requested = version_key(version)
    current = version_key(latest["tag_name"])
    if requested is None or current is None:
        raise PublicationError(
            "Cannot compare release versions with Latest; pass --make-latest or --no-make-latest")
    # Equal versions at a different commit are not promoted implicitly.
    return requested > current


def verify_latest_state(api, base, release_id, promote_latest):
    latest = current_latest(api, base)
    is_latest = latest is not None and object_id(latest) == release_id
    if promote_latest and not is_latest:
        raise PublicationError("GitHub did not confirm the published release as Latest")
    if not promote_latest and is_latest:
        raise PublicationError("Release unexpectedly replaced Latest")


def latest_identity(latest):
    return None if latest is None else (object_id(latest), latest["tag_name"])


def verify_latest_unchanged(api, base, before):
    if latest_identity(current_latest(api, base)) != latest_identity(before):
        raise PublicationError("Prerelease publication changed the current Latest release")


def recheck_validation(api, repository, sha, expected):
    expected = positive_validation_identity(expected)
    try:
        result = validation_gate.verify_validation(ValidationApi(api), repository, sha)
    except validation_gate.ValidationError as error:
        raise PublicationError(f"Final Validation recheck failed: {error}") from None
    actual = positive_validation_identity((result.get("run_id"), result.get("attempt")))
    if actual != expected:
        raise PublicationError("Validation run/attempt changed after the build evidence was recorded")
    return actual


def tag_matches(api, base, tag, sha):
    reference = api.request("GET", base + "/git/ref/tags/" + quote(tag, safe=""), missing=True)
    if reference is None:
        return False
    target, seen = reference.get("object", {}), set()
    for _ in range(8):
        digest = target.get("sha", "")
        if not isinstance(digest, str) or not re.fullmatch(r"[0-9a-f]{40}", digest) or digest in seen:
            raise PublicationError("Release tag has an invalid or cyclic target")
        seen.add(digest)
        if target.get("type") == "commit":
            if digest != sha:
                raise PublicationError("Existing release tag points to a different commit; refusing to move it")
            return True
        if target.get("type") != "tag":
            break
        target = api.request("GET", base + "/git/tags/" + digest).get("object", {})
    raise PublicationError("Release tag does not resolve to the expected commit")


def release_assets(api, base, release_id):
    records, ids = [], set()
    for page in range(1, 12):
        batch = api.request("GET", base + f"/releases/{release_id}/assets?per_page=100&page={page}")
        if not isinstance(batch, list) or len(batch) > 100:
            raise PublicationError("GitHub API returned an invalid release asset page")
        for item in batch:
            item_id = object_id(item)
            if item_id in ids:
                raise PublicationError("GitHub API repeated a release asset across pages")
            ids.add(item_id)
        records.extend(batch)
        if len(batch) < 100:
            return records
    raise PublicationError("Release asset pagination exceeded the limit")


def asset_matches(asset, expected):
    return (asset.get("name") == expected["name"] and type(asset.get("size")) is int and
            asset["size"] == expected["size"] and asset.get("digest") == expected["digest"] and
            asset.get("state") == "uploaded")


def verify_assets(actual, expected):
    if len(actual) != len(expected) or {item.get("name") for item in actual} != set(expected):
        raise PublicationError("Release must contain exactly the four expected assets")
    if any(not asset_matches(item, expected[item["name"]]) for item in actual):
        raise PublicationError("Release asset name, size or SHA-256 digest differs from the local artifact")


def collect_assets(version, root=Path(".")):
    apk = f"magpie-mobile-{version}.apk"
    paths = [root / apk, root / (apk + ".sha256"), root / "build-info.txt",
             root / "release-artifacts/build-tmp/mobile-core-build-info.txt"]
    result = {}
    for path in paths:
        digest = hashlib.sha256()
        with path.open("rb") as stream:
            for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                digest.update(chunk)
        size = path.stat().st_size
        if size <= 0:
            raise PublicationError("A required local release artifact is empty")
        result[path.name] = {"name": path.name, "path": path, "size": size,
                             "digest": "sha256:" + digest.hexdigest()}
    expected_checksum = result[apk]["digest"][7:] + "  " + apk + "\n"
    if paths[1].read_text() != expected_checksum:
        raise PublicationError("Local APK checksum does not match the APK")
    return result


def publish_release(api, repository, sha, version, notes, expected, *,
                    expected_validation, validation_check=None, make_latest=None,
                    automatic_guard=None, prerelease=False):
    if (not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repository) or
            not re.fullmatch(r"[0-9a-f]{40}", sha) or
            not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]*", version)):
        raise PublicationError("Release repository, commit or version is invalid")
    expected_validation = positive_validation_identity(expected_validation)
    if type(prerelease) is not bool:
        raise PublicationError("prerelease must be true or false")
    if prerelease and make_latest is True:
        raise PublicationError("A prerelease cannot be made Latest")
    if automatic_guard is not None and make_latest is False and not prerelease:
        raise PublicationError("Automatic publication cannot use --no-make-latest")
    apk = f"magpie-mobile-{version}.apk"
    if set(expected) != {apk, apk + ".sha256", "build-info.txt", "mobile-core-build-info.txt"}:
        raise PublicationError("Exactly the four fixed release artifact names are required")
    base, tag = "/repos/" + repository, f"v{version}-{sha[:8]}"
    title = f"Magpie-Mobile {version} ({sha[:8]})"
    latest_before = current_latest(api, base)
    promote_latest = False if prerelease else should_promote_latest(latest_before, version, tag, make_latest)

    def final_validation_check():
        if validation_check is None:
            recheck_validation(api, repository, sha, expected_validation)
        else:
            try:
                result = validation_check()
            except validation_gate.ValidationError as error:
                raise PublicationError(f"Final Validation recheck failed: {error}") from None
            actual = positive_validation_identity((result.get("run_id"), result.get("attempt")))
            if actual != expected_validation:
                raise PublicationError("Validation run/attempt changed after the build evidence was recorded")
        if automatic_guard is not None:
            automatic_guard(current_latest(api, base), already_public=already_public)

    release = api.request("GET", base + "/releases/tags/" + quote(tag, safe=""), missing=True)
    has_tag = tag_matches(api, base, tag, sha)
    already_public = release is not None and release.get("draft") is False
    if automatic_guard is not None:
        automatic_guard(latest_before, already_public=already_public)
    if release is not None:
        if release.get("tag_name") != tag or type(release.get("draft")) is not bool:
            raise PublicationError("GitHub API returned a different or invalid release")
        release_id = object_id(release)
        if not release["draft"]:
            if not has_tag:
                raise PublicationError("Published release tag is missing; refusing to alter the release")
            if release.get("prerelease") is not prerelease:
                raise PublicationError("Published release channel differs from the requested channel")
            verify_assets(release_assets(api, base, release_id), expected)
            final_validation_check()
            if prerelease:
                verify_latest_unchanged(api, base, latest_before)
            else:
                verify_latest_state(api, base, release_id, promote_latest)
            latest_outcome = "Latest" if promote_latest else "current Latest preserved"
            return tag, f"already public; assets and {latest_outcome} verified, release left unchanged"
        if release.get("prerelease") is not prerelease:
            raise PublicationError("Draft release channel differs from the requested channel")
        if not has_tag and release.get("target_commitish") != sha:
            raise PublicationError("Existing draft targets a different commit")
    if not has_tag:
        try:
            api.request("POST", base + "/git/refs", {"ref": "refs/tags/" + tag, "sha": sha})
        except PublicationError as error:
            if error.status != 422 or not tag_matches(api, base, tag, sha):
                raise
    if release is None:
        release = api.request("POST", base + "/releases", {
            "tag_name": tag, "target_commitish": sha, "name": title, "body": notes,
            "draft": True, "prerelease": prerelease, "make_latest": "false",
        })
    release_id = object_id(release)

    def require_draft():
        current = api.request("GET", base + f"/releases/{release_id}")
        if (current.get("draft") is not True or current.get("tag_name") != tag or
                current.get("prerelease") is not prerelease or object_id(current) != release_id):
            raise PublicationError("Release is no longer the expected draft; refusing to modify it")

    require_draft()
    existing = release_assets(api, base, release_id)
    names = [item.get("name") for item in existing]
    if len(set(names)) != len(names) or any(name not in expected for name in names):
        raise PublicationError("Draft contains unexpected or duplicate assets; refusing automatic cleanup")
    for name, asset in expected.items():
        previous = next((item for item in existing if item.get("name") == name), None)
        if previous is not None and asset_matches(previous, asset):
            continue
        if previous is not None:
            require_draft()  # Only an unpublished draft may have an asset replaced on retry.
            api.request("DELETE", base + f"/releases/assets/{object_id(previous)}")
        require_draft()
        api.request("POST", base + f"/releases/{release_id}/assets?name=" + quote(name, safe=""),
                    upload=asset["path"])
    if not tag_matches(api, base, tag, sha):
        raise PublicationError("Release tag disappeared before publication")
    require_draft()
    verify_assets(release_assets(api, base, release_id), expected)
    latest_now = current_latest(api, base)
    if (None if latest_now is None else (object_id(latest_now), latest_now["tag_name"])) != (
            None if latest_before is None else (object_id(latest_before), latest_before["tag_name"])):
        raise PublicationError("Latest changed while staging the release; retry publication")
    # This is deliberately the last check after the potentially long attachment
    # upload and before the public PATCH. A newer or changed Validation blocks.
    final_validation_check()
    if prerelease:
        verify_latest_unchanged(api, base, latest_before)
    published = api.request("PATCH", base + f"/releases/{release_id}", {
        "name": title, "body": notes, "draft": False, "prerelease": prerelease,
        "make_latest": "true" if promote_latest else "false",
    })
    if (object_id(published) != release_id or published.get("tag_name") != tag or
            published.get("draft") is not False or published.get("prerelease") is not prerelease):
        raise PublicationError("GitHub API did not confirm the requested public release state")
    if prerelease:
        verify_latest_unchanged(api, base, latest_before)
    else:
        verify_latest_state(api, base, release_id, promote_latest)
    outcome = "published Latest" if promote_latest else "published without replacing Latest"
    return tag, outcome + " after verifying all four assets"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True)
    parser.add_argument("--notes-file", required=True, type=Path)
    parser.add_argument("--validation-run-id", default=os.environ.get("VALIDATION_RUN_ID"))
    parser.add_argument("--validation-attempt", default=os.environ.get("VALIDATION_ATTEMPT"))
    parser.add_argument("--validation-url", default=os.environ.get("VALIDATION_URL"))
    latest = parser.add_mutually_exclusive_group()
    latest.add_argument("--make-latest", dest="make_latest", action="store_const", const=True)
    latest.add_argument("--no-make-latest", dest="make_latest", action="store_const", const=False)
    channel = parser.add_mutually_exclusive_group()
    channel.add_argument("--prerelease", dest="prerelease", action="store_true")
    channel.add_argument("--no-prerelease", dest="prerelease", action="store_false")
    parser.set_defaults(prerelease=None)
    args = parser.parse_args()
    try:
        token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
        if not token:
            raise PublicationError("A GitHub token with contents:write is required")
        if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]*", args.version):
            raise PublicationError("Release version is invalid")
        repository = os.environ.get("GITHUB_REPOSITORY", "")
        automatic_mode = os.environ.get("UPSTREAM_AUTO_RELEASE", "false")
        if automatic_mode not in ("true", "false"):
            raise PublicationError("UPSTREAM_AUTO_RELEASE must be true or false")
        prerelease_mode = os.environ.get("PRE_RELEASE_RELEASE", "false")
        if prerelease_mode not in ("true", "false"):
            raise PublicationError("PRE_RELEASE_RELEASE must be true or false")
        prerelease = prerelease_mode == "true" if args.prerelease is None else args.prerelease
        if args.validation_run_id is not None or args.validation_attempt is not None:
            try:
                expected_validation = (int(args.validation_run_id), int(args.validation_attempt))
            except (TypeError, ValueError):
                raise PublicationError("Validation run id and attempt must both be positive integers") from None
        else:
            expected_validation = validation_url_identity(args.validation_url, repository)
        api, sha, expected = GitHubApi(token), os.environ.get("GITHUB_SHA", ""), collect_assets(args.version)
        automatic_guard = None
        if automatic_mode == "true":
            automatic_guard = automatic_release_guard(
                api, repository, sha, args.version, expected,
                base_branch=os.environ.get("UPSTREAM_BASE_BRANCH", ""),
                candidate_branch=os.environ.get("GITHUB_REF_NAME", ""), prerelease=prerelease)
        tag, outcome = publish_release(
            api, repository, sha, args.version, args.notes_file.read_text(), expected,
            expected_validation=expected_validation, make_latest=args.make_latest,
            automatic_guard=automatic_guard, prerelease=prerelease)
        print(f"PASS: {outcome}: {tag}")
        return 0
    except PublicationError as error:
        print(f"Release publication stopped: {error}. Build artifacts remain in Actions.", file=sys.stderr)
    except (OSError, ValueError, TypeError, AttributeError):
        print("Release publication stopped: invalid metadata or unreadable local artifact.", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())

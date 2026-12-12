#!/usr/bin/env python3
"""Validate one upstream candidate, fast-forward its base, and publish it in Actions."""
import argparse
import datetime
import hashlib
import importlib.util
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time
from urllib.parse import quote, urlencode
import zipfile


def load_publisher():
    path = Path(__file__).with_name("publish-verified-release.py")
    spec = importlib.util.spec_from_file_location("upstream_release_publisher", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


publisher = load_publisher()
gate = publisher.validation_gate
POLL_SECONDS = 20


class CompletionError(Exception):
    """A credential-free reason to stop automatic publication."""


class Deadline:
    def __init__(self, seconds, clock=time.monotonic, sleep=time.sleep):
        self.clock, self.sleep = clock, sleep
        self.end = clock() + seconds

    def remaining(self):
        remaining = self.end - self.clock()
        if remaining <= 0:
            raise CompletionError("Automatic release exceeded its timeout")
        return remaining

    def pause(self):
        self.sleep(min(POLL_SECONDS, self.remaining()))


class TimedOpener:
    def __init__(self, opener, deadline):
        self.opener, self.deadline = opener, deadline

    def open(self, request, timeout):
        return self.opener.open(request, timeout=min(timeout, self.deadline.remaining()))


class GitHubApi(publisher.GitHubApi):
    def __init__(self, token, deadline):
        super().__init__(token)
        self.opener = TimedOpener(self.opener, deadline)

    def get(self, path, params=None):
        if params:
            path += "?" + urlencode(params)
        return self.request("GET", path)


def branch_name(value):
    if (not isinstance(value, str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._/-]*", value)
            or value.startswith("refs/") or ".." in value or "//" in value
            or any(part.startswith(".") or part.endswith((".", ".lock"))
                   for part in value.split("/"))
            or value.endswith("/")):
        raise CompletionError("Expected an unqualified branch name")
    return value


def ref_sha(api, repository, branch):
    record = api.get(f"/repos/{repository}/git/ref/heads/" + quote(branch, safe=""))
    target = record.get("object", {})
    if (record.get("ref") != "refs/heads/" + branch or target.get("type") != "commit"
            or not re.fullmatch(r"[0-9a-f]{40}", target.get("sha", ""))):
        raise CompletionError("GitHub returned an invalid branch reference")
    return target["sha"]


def check_refs(api, repository, base_branch, base_sha, candidate_ref, candidate_sha):
    if ref_sha(api, repository, candidate_ref) != candidate_sha:
        raise CompletionError("Candidate branch no longer identifies the expected commit")
    current = ref_sha(api, repository, base_branch)
    if current not in (base_sha, candidate_sha):
        raise CompletionError("Maintenance branch changed; refusing to overwrite it")
    return current


def read_version(path):
    matches = re.findall(r'^\s*versionName\s*=\s*"([A-Za-z0-9][A-Za-z0-9._-]*)"\s*$',
                         path.read_text(encoding="utf-8"), re.MULTILINE)
    if len(matches) != 1:
        raise CompletionError("Expected exactly one application versionName")
    return matches[0]


def published_release(api, repository, candidate_sha, version):
    base = "/repos/" + repository
    tag = f"v{version}-{candidate_sha[:8]}"
    release = api.request("GET", base + "/releases/tags/" + quote(tag, safe=""), missing=True)
    if release is None or release.get("draft") is True:
        return False
    if (release.get("tag_name") != tag or release.get("draft") is not False
            or release.get("prerelease") is not True):
        raise CompletionError("Existing public release has an invalid identity or state")
    latest = publisher.current_latest(api, base)
    if latest is not None and publisher.object_id(latest) == publisher.object_id(release):
        raise CompletionError("Upstream prerelease unexpectedly replaced Latest")
    if not publisher.tag_matches(api, base, tag, candidate_sha):
        raise CompletionError("Existing public release does not have the expected commit tag")
    assets = publisher.release_assets(api, base, publisher.object_id(release))
    apk = f"magpie-mobile-{version}.apk"
    expected = {apk, apk + ".sha256", "build-info.txt", "mobile-core-build-info.txt"}
    if len(assets) != 4 or {asset.get("name") for asset in assets} != expected:
        raise CompletionError("Existing public release does not contain its four fixed assets")
    for asset in assets:
        digest = asset.get("digest")
        if (asset.get("state") != "uploaded" or type(asset.get("size")) is not int
                or asset["size"] <= 0
                or not isinstance(digest, str) or not re.fullmatch(r"sha256:[0-9a-f]{64}", digest)):
            raise CompletionError("Existing public release assets lack complete SHA-256 evidence")
    return {**release, "verified_assets": assets}


def completion_result(repository, sha, version, outcome, release, validation=None, build=None):
    root = f"https://github.com/{repository}"
    result = {"outcome": outcome, "release_url": root + f"/releases/tag/v{version}-{sha[:8]}",
              "validation_url": validation["url"] if validation else None,
              "build_url": (root + f"/actions/runs/{build['id']}/attempts/{build['run_attempt']}"
                            if build else None)}
    body = release.get("body", "")
    run_url = re.escape(root) + r"/actions/runs/[1-9][0-9]*(?:/attempts/[1-9][0-9]*)?"
    if isinstance(body, str):
        for field, label in (("validation_url", r"同提交验证结果[^\]]*"), ("build_url", "构建流程")):
            matches = re.findall(r"\[" + label + r"\]\((" + run_url + r")\)", body)
            if matches and not result[field]:
                result[field] = matches[-1]
    return result


def write_summary(result, path):
    with path.open("a", encoding="utf-8") as stream:
        stream.write(f"\n自动上游发布：{result['outcome']}\n\n")
        stream.write(f"- [Release 与四项签名构建附件]({result['release_url']})\n")
        for label, field in (("Validation", "validation_url"), ("Signed build", "build_url")):
            if result[field]:
                stream.write(f"- [{label}]({result[field]})\n")
            else:
                stream.write(f"- {label}：请见 Release 的 build-info.txt 中已有运行记录\n")


def workflow(api, repository, filename):
    record = api.get(f"/repos/{repository}/actions/workflows/{filename}")
    identity = gate.positive_integer(record.get("id"), "workflow id")
    if record.get("path") != ".github/workflows/" + filename:
        raise CompletionError("GitHub returned a different workflow")
    return identity


def workflow_runs(api, repository, filename, branch):
    return gate.all_pages(api, f"/repos/{repository}/actions/workflows/{filename}/runs",
                          "workflow_runs", {"branch": branch})


def check_run(run, repository, filename, identity, branch, sha):
    if (run.get("head_sha") != sha or run.get("head_branch") != branch
            or run.get("event") != "workflow_dispatch"
            or run.get("workflow_id") != identity
            or run.get("path") != ".github/workflows/" + filename
            or not gate.same_repository(run.get("repository"), repository)
            or not gate.same_repository(run.get("head_repository"), repository)):
        raise CompletionError("Dispatched workflow does not match the exact candidate identity")
    origin, head = run["repository"], run["head_repository"]
    if (gate.positive_integer(origin.get("id"), "repository id")
            != gate.positive_integer(head.get("id"), "head repository id")):
        raise CompletionError("Dispatched workflow used a foreign head repository")
    gate.positive_integer(run.get("id"), "run id")
    gate.positive_integer(run.get("run_attempt"), "run attempt")


def run_order(run):
    try:
        timestamp = run.get("run_started_at") or run["created_at"]
        started = datetime.datetime.fromisoformat(timestamp.replace("Z", "+00:00"))
        if started.tzinfo is None:
            raise ValueError()
        return started, run["run_attempt"], run["id"]
    except (KeyError, AttributeError, TypeError, ValueError):
        raise CompletionError("Workflow run timestamp is missing or invalid") from None


def completed_success(run, label):
    if run.get("status") != "completed":
        return False
    if run.get("conclusion") != "success":
        raise CompletionError(f"{label} failed; automatic publication stopped")
    return True


def check_jobs(api, repository, run, required):
    run_id, attempt, sha = run["id"], run["run_attempt"], run["head_sha"]
    path = f"/repos/{repository}/actions/runs/{run_id}/attempts/{attempt}/jobs"
    jobs = gate.all_pages(api, path, "jobs")
    for job in jobs:
        if (gate.positive_integer(job.get("run_id"), "job run id"),
                gate.positive_integer(job.get("run_attempt"), "job attempt"),
                job.get("head_sha")) != (run_id, attempt, sha):
            raise CompletionError("Workflow jobs belong to a different commit or attempt")
    for name in required:
        matches = [job for job in jobs if job.get("name") == name]
        if (len(matches) != 1 or matches[0].get("status") != "completed"
                or matches[0].get("conclusion") != "success"):
            raise CompletionError(f"Required workflow job {name} did not execute successfully")


def latest_signed_run(api, repository, sha):
    identity = workflow(api, repository, "build.yml")
    candidates = []
    records = gate.all_pages(api, f"/repos/{repository}/actions/workflows/build.yml/runs", "workflow_runs")
    for run in records:
        if (run.get("head_sha") != sha or run.get("event") != "workflow_dispatch"
                or not gate.same_repository(run.get("repository"), repository)
                or not gate.same_repository(run.get("head_repository"), repository)):
            continue
        branch = branch_name(run.get("head_branch"))
        check_run(run, repository, "build.yml", identity, branch, sha)
        candidates.append(run)
    if not candidates:
        raise CompletionError("No trusted signed-build run exists for the public release commit")
    return max(candidates, key=run_order), identity


def verify_signed_run(api, repository, sha):
    selected, identity = latest_signed_run(api, repository, sha)
    path = f"/repos/{repository}/actions/runs/{selected['id']}"
    run = api.get(path)
    check_run(run, repository, "build.yml", identity, selected["head_branch"], sha)
    if run["id"] != selected["id"] or not completed_success(run, "Latest signed build"):
        raise CompletionError("Latest signed-build attempt has not completed successfully")
    check_jobs(api, repository, run, ("build", "publish"))
    live = api.get(path)
    check_run(live, repository, "build.yml", identity, selected["head_branch"], sha)
    if ((live["id"], live["run_attempt"]) != (run["id"], run["run_attempt"])
            or not completed_success(live, "Latest signed build")):
        raise CompletionError("Signed-build attempt changed while checking public release evidence")
    latest, _ = latest_signed_run(api, repository, sha)
    if ((latest["id"], latest["run_attempt"]) != (run["id"], run["run_attempt"])
            or not completed_success(latest, "Latest signed build")):
        raise CompletionError("Latest signed-build identity changed while checking public release evidence")
    return run


def public_asset_text(api, repository, asset):
    text = api.asset_text(f"/repos/{repository}/releases/assets/{publisher.object_id(asset)}")
    content = text.encode("utf-8")
    if (len(content) != asset["size"]
            or "sha256:" + hashlib.sha256(content).hexdigest() != asset["digest"]):
        raise CompletionError("Public release text differs from its recorded size or SHA-256 digest")
    return text


def stream_digest(stream):
    digest, size = hashlib.sha256(), 0
    for content in iter(lambda: stream.read(1024 * 1024), b""):
        digest.update(content)
        size += len(content)
    return "sha256:" + digest.hexdigest(), size


def download_signed_artifact(repository, artifact_id, destination, timeout):
    try:
        with destination.open("wb") as stream:
            result = subprocess.run(
                ["gh", "api", "--allow-escape-sequences", "--method", "GET",
                 f"/repos/{repository}/actions/artifacts/{artifact_id}/zip"],
                stdout=stream, stderr=subprocess.PIPE, timeout=timeout)
    except (OSError, subprocess.TimeoutExpired):
        raise CompletionError("Original signed-build artifact could not be downloaded") from None
    if result.returncode:
        raise CompletionError("Original signed-build artifact download failed")


def verify_public_artifact(api, repository, sha, build, assets, deadline, download):
    artifacts = gate.all_pages(api, f"/repos/{repository}/actions/runs/{build['id']}/artifacts", "artifacts")
    name = f"signed-release-{sha}-attempt-{build['run_attempt']}"
    matches = [artifact for artifact in artifacts if artifact.get("name") == name]
    if len(matches) != 1:
        raise CompletionError("Public recovery requires exactly one original signed-release artifact")
    artifact = matches[0]
    digest = artifact.get("digest")
    origin = artifact.get("workflow_run", {})
    if (artifact.get("expired") is not False or not isinstance(digest, str)
            or not re.fullmatch(r"sha256:[0-9a-f]{64}", digest)
            or origin.get("id") != build["id"] or origin.get("head_sha") != sha):
        raise CompletionError("Original signed-release artifact is expired or has invalid provenance")
    with tempfile.TemporaryDirectory(prefix="magpie-original-release-") as folder:
        archive = Path(folder) / "signed-release.zip"
        download(repository, publisher.object_id(artifact), archive, deadline.remaining())
        with archive.open("rb") as stream:
            if stream_digest(stream)[0] != digest:
                raise CompletionError("Downloaded signed-release archive differs from its Actions SHA-256 digest")
        try:
            with zipfile.ZipFile(archive) as signed:
                apk = next(name for name in assets if name.endswith(".apk"))
                for entry, name in (("app/build/outputs/apk/release/app-release.apk", apk),
                                    ("build-tmp/mobile-core-build-info.txt", "mobile-core-build-info.txt")):
                    with signed.open(entry) as stream:
                        actual = stream_digest(stream)
                    if actual != (assets[name]["digest"], assets[name]["size"]):
                        raise CompletionError("Public release payload differs from the original signed Actions artifact")
                path = Path(__file__).with_name("verify-apk-signature.py")
                spec = importlib.util.spec_from_file_location("public_release_signature_pin", path)
                verifier = importlib.util.module_from_spec(spec)
                spec.loader.exec_module(verifier)
                signature = signed.read("build-tmp/apk-signature.txt").decode("utf-8")
                if signature != "PASS: fixed release signing certificate SHA256=" + verifier.EXPECTED_SHA256 + "\n":
                    raise CompletionError("Original signed artifact does not record the pinned release certificate")
        except (OSError, KeyError, UnicodeDecodeError, zipfile.BadZipFile):
            raise CompletionError("Original signed-release archive is missing readable payload or signature evidence") from None


def verify_publication_evidence(api, repository, sha, build, assets, build_info, deadline, download):
    artifacts = gate.all_pages(api, f"/repos/{repository}/actions/runs/{build['id']}/artifacts", "artifacts")
    name = f"publication-evidence-{sha}-attempt-{build['run_attempt']}"
    matches = [artifact for artifact in artifacts if artifact.get("name") == name]
    if len(matches) != 1:
        raise CompletionError("Public recovery requires exactly one publication-evidence artifact for the selected attempt")
    artifact = matches[0]
    digest = artifact.get("digest")
    origin = artifact.get("workflow_run", {})
    if (artifact.get("expired") is not False or not isinstance(digest, str)
            or not re.fullmatch(r"sha256:[0-9a-f]{64}", digest)
            or origin.get("id") != build["id"] or origin.get("head_sha") != sha):
        raise CompletionError("Publication-evidence artifact is expired or has invalid provenance")
    with tempfile.TemporaryDirectory(prefix="magpie-publication-evidence-") as folder:
        archive = Path(folder) / "publication-evidence.zip"
        download(repository, publisher.object_id(artifact), archive, deadline.remaining())
        with archive.open("rb") as stream:
            if stream_digest(stream)[0] != digest:
                raise CompletionError("Downloaded publication-evidence archive differs from its Actions SHA-256 digest")
        try:
            with zipfile.ZipFile(archive) as evidence:
                names = evidence.namelist()
                if len(names) != len(assets) or set(names) != set(assets):
                    raise CompletionError("Publication-evidence archive does not contain exactly the four public assets")
                for name, asset in assets.items():
                    with evidence.open(name) as stream:
                        if stream_digest(stream) != (asset["digest"], asset["size"]):
                            raise CompletionError("Public release attachment differs from its publication-evidence artifact")
                with evidence.open("build-info.txt") as stream:
                    published_info = stream.read(64 * 1024 + 1)
                if published_info != build_info.encode("utf-8"):
                    raise CompletionError("Public build-info differs from the exact publication-evidence bytes")
                fields = publisher.build_info_fields(published_info.decode("utf-8"), {"Actions run"})
                expected_run = (f"https://github.com/{repository}/actions/runs/"
                                f"{build['id']}/attempts/{build['run_attempt']}")
                if fields["Actions run"] != expected_run:
                    raise CompletionError("Publication-evidence build-info does not identify the selected build attempt")
        except (OSError, KeyError, UnicodeDecodeError, zipfile.BadZipFile):
            raise CompletionError("Publication-evidence archive is missing readable release files") from None


def verify_public_release(api, repository, sha, version, release, root, deadline, download):
    validation = gate.verify_validation(api, repository, sha)
    build = verify_signed_run(api, repository, sha)
    base = "/repos/" + repository
    assets = release["verified_assets"]
    expected = {asset["name"]: asset for asset in assets}
    apk = f"magpie-mobile-{version}.apk"
    if set(expected) != {apk, apk + ".sha256", "build-info.txt", "mobile-core-build-info.txt"}:
        raise CompletionError("Public release assets changed while checking its evidence")
    publisher.verify_assets(assets, expected)
    info = public_asset_text(api, repository, expected["build-info.txt"])
    checksum = public_asset_text(api, repository, expected[apk + ".sha256"])
    if checksum != expected[apk]["digest"][7:] + "  " + apk + "\n":
        raise CompletionError("Public APK checksum does not match its asset digest and filename")
    fields = publisher.build_info_fields(
        info, {"Package", "Actions run", "Validation", "Validation attempt", "Publication", "ReleaseChannel"})
    attempt = re.fullmatch(r"([1-9][0-9]*)(?: \([^\r\n]*\))?", fields["Validation attempt"])
    if (fields["Package"] != "cc.fplj.magpiemobile" or fields["Validation"] != validation["url"]
            or attempt is None or int(attempt.group(1)) != validation["attempt"]
            or fields["Actions run"] !=
            f"https://github.com/{repository}/actions/runs/{build['id']}/attempts/{build['run_attempt']}"
            or fields["Publication"] !=
            "automatic upstream release after exact-commit Validation and maintained-branch promotion"
            or fields["ReleaseChannel"] != "prerelease"):
        raise CompletionError("Public build-info does not identify the verified package, Validation and signed build")
    with tempfile.TemporaryDirectory(prefix="magpie-public-evidence-") as folder:
        path = Path(folder) / "build-info.txt"
        path.write_bytes(info.encode("utf-8"))
        evidence = {"build-info.txt": {**expected["build-info.txt"], "path": path}}
        publisher.automatic_source_metadata(Path(root), sha, version, evidence)
    verify_public_artifact(api, repository, sha, build, expected, deadline, download)
    verify_publication_evidence(api, repository, sha, build, expected, info, deadline, download)
    final_validation = gate.verify_validation(api, repository, sha)
    final_build = verify_signed_run(api, repository, sha)
    if (final_validation != validation
            or (final_build["id"], final_build["run_attempt"]) != (build["id"], build["run_attempt"])):
        raise CompletionError("Public release verification changed while reading its evidence")
    current = published_release(api, repository, sha, version)
    if not current or publisher.object_id(current) != publisher.object_id(release):
        raise CompletionError("Public release identity changed while checking its original artifact")
    publisher.verify_assets(current["verified_assets"], expected)
    if {publisher.object_id(asset) for asset in current["verified_assets"]} != {
            publisher.object_id(asset) for asset in assets}:
        raise CompletionError("Public release attachments were replaced while checking their original artifact")
    return validation, build


def dispatch_and_wait(api, repository, filename, branch, sha, required, deadline, inputs=None):
    identity = workflow(api, repository, filename)
    before = max((run["id"] for run in workflow_runs(api, repository, filename, branch)), default=0)
    api.request("POST", f"/repos/{repository}/actions/workflows/{filename}/dispatches",
                {"ref": branch, "inputs": inputs or {}})
    while True:
        deadline.remaining()
        candidates = [run for run in workflow_runs(api, repository, filename, branch)
                      if run["id"] > before and run.get("head_sha") == sha
                      and run.get("head_branch") == branch and run.get("event") == "workflow_dispatch"
                      and gate.same_repository(run.get("repository"), repository)
                      and gate.same_repository(run.get("head_repository"), repository)]
        if candidates:
            for candidate in candidates:
                check_run(candidate, repository, filename, identity, branch, sha)
            selected = max(candidates, key=run_order)
            run = api.get(f"/repos/{repository}/actions/runs/{selected['id']}")
            check_run(run, repository, filename, identity, branch, sha)
            if run["id"] != selected["id"]:
                raise CompletionError("GitHub returned a different dispatched run")
            if completed_success(run, filename):
                check_jobs(api, repository, run, required)
                live = api.get(f"/repos/{repository}/actions/runs/{run['id']}")
                check_run(live, repository, filename, identity, branch, sha)
                if (live["id"], live["run_attempt"]) != (run["id"], run["run_attempt"]):
                    raise CompletionError("Dispatched run attempt changed while checking its jobs")
                if not completed_success(live, filename):
                    raise CompletionError("Dispatched run no longer has a successful attempt")
                return run
        deadline.pause()


def wait_validation(api, repository, sha, deadline):
    identity = workflow(api, repository, "validate.yml")
    base = "/repos/" + repository
    while True:
        deadline.remaining()
        try:
            selected = gate.latest_run(api, base, repository, sha, identity)
        except gate.ValidationPending:
            deadline.pause()
            continue
        run = api.get(base + f"/actions/runs/{selected['id']}")
        gate.check_run_identity(run, repository, sha, identity)
        if run["id"] != selected["id"]:
            raise CompletionError("GitHub returned a different Validation run")
        if completed_success(run, "Latest Validation"):
            return gate.verify_validation(api, repository, sha)
        deadline.pause()


def push_candidate(repository, sha, branch, timeout):
    try:
        result = subprocess.run(
            ["git", "push", "--porcelain", f"https://github.com/{repository}.git",
             f"{sha}:refs/heads/{branch}"], capture_output=True, text=True, timeout=timeout)
    except (OSError, subprocess.TimeoutExpired):
        raise CompletionError("Maintenance branch fast-forward did not complete") from None
    if result.returncode:
        raise CompletionError("Maintenance branch fast-forward was rejected; no force push was attempted")


def promote_candidate(api, repository, base_branch, base_sha, candidate_ref, candidate_sha,
                      deadline, push):
    current = check_refs(api, repository, base_branch, base_sha, candidate_ref, candidate_sha)
    if current != candidate_sha:
        push(repository, candidate_sha, base_branch, deadline.remaining())
    if check_refs(api, repository, base_branch, base_sha, candidate_ref, candidate_sha) != candidate_sha:
        raise CompletionError("Maintenance branch did not advance to the verified candidate")


def complete_release(api, repository, base_branch, base_sha, candidate_ref, candidate_sha,
                     version, deadline, push=push_candidate, *, root=Path("."),
                     download=download_signed_artifact):
    deadline.remaining()
    if (not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repository)
            or any(not re.fullmatch(r"[0-9a-f]{40}", value) for value in (base_sha, candidate_sha))):
        raise CompletionError("Repository and full commit identities are required")
    branch_name(base_branch)
    branch_name(candidate_ref)
    if base_branch == candidate_ref and base_sha != candidate_sha:
        raise CompletionError("A recovery on the maintenance branch requires matching commit identities")
    check_refs(api, repository, base_branch, base_sha, candidate_ref, candidate_sha)
    base = "/repos/" + repository
    latest_before = publisher.current_latest(api, base)
    release = published_release(api, repository, candidate_sha, version)
    if release:
        validation, build = verify_public_release(
            api, repository, candidate_sha, version, release, root, deadline, download)
        publisher.verify_latest_unchanged(api, base, latest_before)
        promote_candidate(api, repository, base_branch, base_sha, candidate_ref, candidate_sha, deadline, push)
        publisher.verify_latest_unchanged(api, base, latest_before)
        deadline.remaining()
        return completion_result(
            repository, candidate_sha, version,
            "already published; verified public evidence preserved and maintenance branch checked",
            release, validation, build)
    dispatch_and_wait(api, repository, "validate.yml", candidate_ref, candidate_sha,
                      gate.REQUIRED_JOBS, deadline)
    wait_validation(api, repository, candidate_sha, deadline)
    promote_candidate(api, repository, base_branch, base_sha, candidate_ref, candidate_sha, deadline, push)
    validation = wait_validation(api, repository, candidate_sha, deadline)
    if check_refs(api, repository, base_branch, base_sha, candidate_ref, candidate_sha) != candidate_sha:
        raise CompletionError("Maintenance branch changed before signed publication")
    build = dispatch_and_wait(api, repository, "build.yml", candidate_ref, candidate_sha,
                              ("build", "publish"), deadline, {
                                  "publish_release": "true", "latest_mode": "auto",
                                  "prerelease_release": "true",
                                  "upstream_auto_release": "true", "upstream_base_branch": base_branch,
                              })
    release = published_release(api, repository, candidate_sha, version)
    if not release:
        raise CompletionError("Signed workflow succeeded without the expected public release")
    if check_refs(api, repository, base_branch, base_sha, candidate_ref, candidate_sha) != candidate_sha:
        raise CompletionError("Release is public but the maintenance branch changed; inspect the recorded run")
    publisher.verify_latest_unchanged(api, base, latest_before)
    deadline.remaining()
    return completion_result(
        repository, candidate_sha, version,
        "published after exact-commit Validation, fast-forward and signed-build verification",
        release, validation, build)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repository", required=True)
    parser.add_argument("--base-branch", required=True)
    parser.add_argument("--base-sha", required=True)
    parser.add_argument("--candidate-ref", required=True)
    parser.add_argument("--candidate-sha", required=True)
    parser.add_argument("--timeout-seconds", type=int, default=6600)
    args = parser.parse_args()
    try:
        if args.timeout_seconds <= 0:
            raise CompletionError("Timeout must be a positive number of seconds")
        token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
        if not token:
            raise CompletionError("A GitHub token with Actions and repository write access is required")
        deadline = Deadline(args.timeout_seconds)
        version = read_version(Path("app/build.gradle.kts"))
        result = complete_release(
            GitHubApi(token, deadline), args.repository, args.base_branch, args.base_sha,
            args.candidate_ref, args.candidate_sha, version, deadline)
        summary = os.environ.get("GITHUB_STEP_SUMMARY")
        if summary:
            write_summary(result, Path(summary))
        print(f"PASS: {result['outcome']}: {result['release_url']}")
        return 0
    except (CompletionError, gate.ValidationError, publisher.PublicationError) as error:
        print(f"Automatic release stopped: {error}", file=sys.stderr)
    except (OSError, ValueError, TypeError, AttributeError, KeyError):
        print("Automatic release stopped: invalid API metadata or unreadable source metadata", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())

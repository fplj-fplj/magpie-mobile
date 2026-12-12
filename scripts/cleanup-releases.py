#!/usr/bin/env python3
"""Delete unprotected GitHub Release objects without deleting Git tags."""
import argparse
from datetime import datetime, timezone
import json
import os
import re
import sys
from urllib.error import HTTPError, URLError
from urllib.request import HTTPRedirectHandler, Request, build_opener


CONFIRMATION = "DELETE RELEASE OBJECTS"
PAGE_SIZE = 100
MAX_PAGES = 10


class CleanupError(Exception):
    def __init__(self, message, status=None):
        super().__init__(message)
        self.status = status


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


class GitHubApi:
    def __init__(self, token):
        self.token = token
        self.opener = build_opener(NoRedirect())

    def request(self, method, path, missing=False):
        request = Request("https://api.github.com" + path, method=method, headers={
            "Accept": "application/vnd.github+json",
            "Authorization": "Bearer " + self.token,
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "magpie-mobile-release-cleanup",
            "Content-Type": "application/json",
        })
        try:
            with self.opener.open(request, timeout=60) as response:
                content = response.read(8 * 1024 * 1024 + 1)
            if len(content) > 8 * 1024 * 1024:
                raise CleanupError("GitHub API response exceeded the size limit")
            return json.loads(content) if content else None
        except HTTPError as error:
            if missing and method == "GET" and error.code == 404:
                return None
            raise CleanupError(f"GitHub API request failed (HTTP {error.code})", error.code) from None
        except (URLError, OSError, ValueError):
            raise CleanupError("GitHub API request or JSON decoding failed") from None


def object_id(record):
    value = record.get("id") if isinstance(record, dict) else None
    if type(value) is not int or value <= 0:
        raise CleanupError("GitHub API returned an invalid Release id")
    return value


def valid_tag(record):
    tag = record.get("tag_name") if isinstance(record, dict) else None
    if not isinstance(tag, str) or not re.fullmatch(r"v[0-9][0-9A-Za-z._-]*", tag):
        raise CleanupError("GitHub API returned an invalid Release tag")
    return tag


def current_latest(api, base):
    latest = api.request("GET", base + "/releases/latest", missing=True)
    if latest is None:
        raise CleanupError("No current Latest release exists; refusing cleanup")
    object_id(latest)
    valid_tag(latest)
    if latest.get("draft") is not False or latest.get("prerelease") is not False:
        raise CleanupError("GitHub API returned an invalid current Latest release")
    return latest


def all_releases(api, base):
    records, ids = [], set()
    for page in range(1, MAX_PAGES + 1):
        batch = api.request("GET", base + f"/releases?per_page={PAGE_SIZE}&page={page}")
        if not isinstance(batch, list) or len(batch) > PAGE_SIZE:
            raise CleanupError("GitHub API returned an invalid Release page")
        for release in batch:
            release_id = object_id(release)
            if release_id in ids:
                raise CleanupError("GitHub API repeated a Release across pages")
            valid_tag(release)
            if type(release.get("draft")) is not bool:
                raise CleanupError("GitHub API returned an invalid Release draft state")
            ids.add(release_id)
        records.extend(batch)
        if len(batch) < PAGE_SIZE:
            return records
    raise CleanupError("Release pagination exceeded the limit")


def cleanup_plan(releases, latest, keep_tags):
    keep = set(keep_tags)
    if not keep:
        raise CleanupError("At least one explicit --keep tag is required")
    invalid = sorted(tag for tag in keep if not re.fullmatch(r"v[0-9][0-9A-Za-z._-]*", tag))
    if invalid:
        raise CleanupError("Invalid protected Release tag: " + ", ".join(invalid))

    by_tag = {}
    for release in releases:
        tag = valid_tag(release)
        if tag in by_tag:
            raise CleanupError("Duplicate Release tag returned by GitHub: " + tag)
        by_tag[tag] = release

    missing = sorted(keep - set(by_tag))
    if missing:
        raise CleanupError("Protected Release tag does not exist: " + ", ".join(missing))
    latest_tag = valid_tag(latest)
    if latest_tag not in keep:
        raise CleanupError("The current Latest tag must be included in --keep: " + latest_tag)
    if latest_tag not in by_tag or object_id(by_tag[latest_tag]) != object_id(latest):
        raise CleanupError("Current Latest is not present in the Release listing")

    unprotected_drafts = sorted(tag for tag, release in by_tag.items()
                                if release["draft"] and tag not in keep)
    if unprotected_drafts:
        raise CleanupError(
            "Unprotected draft Releases exist; resolve them manually: " + ", ".join(unprotected_drafts))

    protected = [by_tag[tag] for tag in sorted(keep)]
    to_delete = [release for tag, release in by_tag.items() if tag not in keep]
    to_delete.sort(key=lambda release: object_id(release))
    return protected, to_delete


def published_at(record):
    value = record.get("published_at") if isinstance(record, dict) else None
    if not isinstance(value, str) or not value:
        raise CleanupError("GitHub API returned a published Release without published_at")
    try:
        timestamp = datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        raise CleanupError("GitHub API returned an invalid Release published_at") from None
    if timestamp.tzinfo is None:
        raise CleanupError("GitHub API returned an invalid Release published_at")
    return timestamp.astimezone(timezone.utc)


def cleanup_newest_plan(releases, latest, keep_newest):
    if type(keep_newest) is not int or keep_newest <= 0:
        raise CleanupError("--keep-newest must be a positive integer")

    by_tag = {}
    for release in releases:
        tag = valid_tag(release)
        if tag in by_tag:
            raise CleanupError("Duplicate Release tag returned by GitHub: " + tag)
        by_tag[tag] = release

    latest_tag = valid_tag(latest)
    latest_id = object_id(latest)
    listed_latest = by_tag.get(latest_tag)
    if listed_latest is None or object_id(listed_latest) != latest_id:
        raise CleanupError("Current Latest is not present in the Release listing")

    published_at(latest)
    by_tag[latest_tag] = latest

    drafts = [release for release in by_tag.values() if release.get("draft") is True]
    undated = [release for release in by_tag.values()
               if release.get("draft") is False and not release.get("published_at")]
    dated = [release for release in by_tag.values()
             if release.get("draft") is False and release.get("published_at")]
    timestamped = [(published_at(release), object_id(release), release) for release in dated]
    timestamped.sort(key=lambda item: (item[0], item[1]), reverse=True)

    selected = [item[2] for item in timestamped[:keep_newest]]
    if not any(object_id(release) == latest_id for release in selected):
        selected.append(latest)
    selected.sort(key=lambda release: (published_at(release), object_id(release)), reverse=True)

    protected_ids = {object_id(release) for release in drafts + undated + selected}
    to_delete = [release for _, _, release in timestamped
                 if object_id(release) not in protected_ids]
    to_delete.sort(key=lambda release: object_id(release))
    protected = drafts + undated + selected
    return protected, to_delete


def release_snapshot(api, base):
    latest = current_latest(api, base)
    releases = all_releases(api, base)
    latest_id = object_id(latest)
    if not any(object_id(release) == latest_id for release in releases):
        latest_tag = valid_tag(latest)
        if any(valid_tag(release) == latest_tag for release in releases):
            raise CleanupError("Release listing has a different object for the current Latest tag")
        # The paginated Release list can lag /releases/latest; use its canonical object.
        releases.append(latest)
    return latest, releases


def cleanup_releases(api, repository, keep_tags=None, *, keep_newest=None, apply=False,
                     confirmation=None, output=print):
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repository or ""):
        raise CleanupError("Repository must be OWNER/NAME")
    if keep_newest is not None:
        if keep_tags is not None:
            raise CleanupError("--keep-newest cannot be combined with --keep")
        if type(keep_newest) is not int or keep_newest <= 0:
            raise CleanupError("--keep-newest must be a positive integer")
    elif keep_tags is None:
        raise CleanupError("Either --keep or --keep-newest is required")
    if apply and confirmation != CONFIRMATION:
        raise CleanupError(f'--apply requires --confirm "{CONFIRMATION}"')
    if not apply and confirmation is not None:
        raise CleanupError("--confirm is only valid with --apply")

    base = "/repos/" + repository
    latest, releases = release_snapshot(api, base)
    latest_id = object_id(latest)
    if keep_newest is None:
        protected, to_delete = cleanup_plan(releases, latest, keep_tags)
    else:
        protected, to_delete = cleanup_newest_plan(releases, latest, keep_newest)
    for release in protected:
        if keep_newest is not None and release.get("draft") is True:
            output(f"KEEP DRAFT {valid_tag(release)} ({object_id(release)})")
        elif keep_newest is not None and not release.get("published_at"):
            output(f"KEEP UNDATED {valid_tag(release)} ({object_id(release)})")
        else:
            output(f"KEEP   {valid_tag(release)} ({object_id(release)})")
    for release in to_delete:
        output(f"DELETE {valid_tag(release)} ({object_id(release)})")
    if not apply:
        output(f"DRY RUN: no Release objects changed; {len(to_delete)} would be deleted")
        return protected, to_delete

    for release in to_delete:
        release_id = object_id(release)
        current = api.request("GET", base + f"/releases/{release_id}")
        if object_id(current) != release_id or valid_tag(current) != valid_tag(release):
            raise CleanupError("Release changed while cleanup was running")
        if current.get("draft") is True:
            raise CleanupError("Refusing to delete a Release that changed into a draft")
        if keep_newest is not None and not current.get("published_at"):
            raise CleanupError("Refusing to delete a Release that is no longer published")
        if keep_newest is not None:
            latest_now, current_releases = release_snapshot(api, base)
            if object_id(latest_now) != latest_id:
                raise CleanupError("Current Latest changed during cleanup; no further deletions")
            current_tag = valid_tag(current)
            found_current = False
            for index, listed in enumerate(current_releases):
                if object_id(listed) == release_id:
                    if valid_tag(listed) != current_tag:
                        raise CleanupError("Release changed while cleanup was running")
                    current_releases[index] = current
                    found_current = True
                elif valid_tag(listed) == current_tag:
                    raise CleanupError("Release listing has a different object for a planned tag")
            if not found_current:
                current_releases.append(current)
            _, still_deletable = cleanup_newest_plan(current_releases, latest_now, keep_newest)
            if not any(object_id(candidate) == release_id for candidate in still_deletable):
                raise CleanupError("Release entered the retention set during cleanup; no further deletions")
        else:
            latest_now = current_latest(api, base)
            if valid_tag(latest_now) not in set(keep_tags):
                raise CleanupError("Current Latest changed to a tag absent from --keep; no further deletions")
            if object_id(latest_now) == release_id:
                raise CleanupError("A planned deletion became Latest; no further deletions")
        # Deleting a Release object does not delete its Git tag.
        api.request("DELETE", base + f"/releases/{release_id}")
        output(f"DELETED {valid_tag(release)} ({release_id}); Git tag retained")
    output(f"APPLIED: deleted {len(to_delete)} Release objects; no Git tag was deleted")
    return protected, to_delete


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repository", default=os.environ.get("GITHUB_REPOSITORY"))
    selection = parser.add_mutually_exclusive_group(required=True)
    selection.add_argument("--keep", action="append",
                           help="Release tag to protect; repeat for every retained Release")
    selection.add_argument("--keep-newest", type=int,
                           help="Keep the newest N published Releases and current Latest")
    parser.add_argument("--apply", action="store_true", help="Perform deletions; default is dry-run")
    parser.add_argument("--confirm", help=f'Use exactly "{CONFIRMATION}" with --apply')
    args = parser.parse_args()
    try:
        token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
        if not token:
            raise CleanupError(
                "A GitHub token is required; dry-run needs contents:read and --apply needs contents:write")
        cleanup_releases(GitHubApi(token), args.repository, args.keep,
                         keep_newest=args.keep_newest, apply=args.apply, confirmation=args.confirm)
        return 0
    except CleanupError as error:
        print(f"Release cleanup stopped: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())

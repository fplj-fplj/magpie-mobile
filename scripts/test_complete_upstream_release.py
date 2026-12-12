#!/usr/bin/env python3
"""Offline API fixtures for serial upstream publication; execute only in Actions."""
import copy
import hashlib
import importlib.util
import io
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import Mock, patch
from urllib.parse import unquote, urlsplit
import zipfile


spec = importlib.util.spec_from_file_location(
    "complete_upstream_release", Path(__file__).with_name("complete-upstream-release.py"))
completion = importlib.util.module_from_spec(spec)
spec.loader.exec_module(completion)
REPOSITORY = "release-fixture/magpie-mobile"
BASE_SHA, SHA = "b" * 40, "a" * 40
BASE_BRANCH, CANDIDATE = "maintenance", "automation/upstream-v0.1.7000"
VERSION = "0.1.81-upstream-v0.1.7000"
BASE = "/repos/" + REPOSITORY
TAG = f"v{VERSION}-{SHA[:8]}"
UPSTREAM_REVISION = "c" * 40
APK_CONTENT = b"synthetic fixed signed APK"
CORE_INFO = b"synthetic original core build evidence\n"
SIGNATURE = ("PASS: fixed release signing certificate SHA256="
             "dee1d3f485ee17a6184178eaab318d6333fb8b67e7276146a30a03e1f9ee09d6\n").encode()


class FakeClock:
    def __init__(self):
        self.now, self.pauses = 0, []

    def clock(self):
        return self.now

    def sleep(self, seconds):
        self.pauses.append(seconds)
        self.now += seconds


def run_record(filename, run_id, branch=CANDIDATE, sha=SHA):
    return {
        "id": run_id, "workflow_id": 41 if filename == "validate.yml" else 42,
        "path": ".github/workflows/" + filename, "head_sha": sha, "head_branch": branch,
        "event": "workflow_dispatch", "status": "completed", "conclusion": "success",
        "run_attempt": 1, "created_at": f"2026-12-10T00:{run_id:02d}:00Z",
        "run_started_at": f"2026-12-10T00:{run_id:02d}:00Z",
        "repository": {"id": 7, "full_name": REPOSITORY},
        "head_repository": {"id": 7, "full_name": REPOSITORY},
    }


class FakeApi:
    def __init__(self):
        self.refs = {BASE_BRANCH: BASE_SHA, CANDIDATE: SHA}
        self.runs = {"validate.yml": [], "build.yml": []}
        self.calls, self.dispatches = [], []
        self.public = False
        self.latest = {"id": 88, "tag_name": "v0.1.80-stable", "draft": False, "prerelease": False}
        self.jobs_change = None
        self.dispatch_change = None
        self.after_push = None
        self.hide_new_runs = False
        self.tag_sha = SHA
        self.release_body = ""
        self.release_prerelease = True
        self.asset_bytes = self.payloads()
        self.release_assets = self.assets()
        self.archive_payloads = {
            "app/build/outputs/apk/release/app-release.apk": APK_CONTENT,
            "build-tmp/mobile-core-build-info.txt": CORE_INFO,
            "build-tmp/apk-signature.txt": SIGNATURE,
        }
        self.after_download = None
        self.refresh_archive()

    @staticmethod
    def payloads():
        apk = f"magpie-mobile-{VERSION}.apk"
        info = (f"Package: cc.fplj.magpiemobile\nVersionName: {VERSION}\nVersionCode: 82\n"
                f"CoreVersion: 0.1.7000-androidhost.4\nUpstreamTag: v0.1.7000\n"
                f"UpstreamRevision: {UPSTREAM_REVISION}\nCommit: {SHA}\nSource: yetone/magpie\n"
                f"Actions run: https://github.com/{REPOSITORY}/actions/runs/20/attempts/1\n"
                "Publication: automatic upstream release after exact-commit Validation and maintained-branch promotion\n"
                "ReleaseChannel: prerelease\n"
                f"Validation: https://github.com/{REPOSITORY}/actions/runs/10/attempts/1\n"
                "Validation attempt: 1 (regression and runtime-emulator completed successfully)\n")
        checksum = hashlib.sha256(APK_CONTENT).hexdigest() + "  " + apk + "\n"
        return {apk: APK_CONTENT, apk + ".sha256": checksum.encode(), "build-info.txt": info.encode(),
                "mobile-core-build-info.txt": CORE_INFO}

    def assets(self):
        return [{"id": index + 1, "name": name, "state": "uploaded", "size": len(content),
                 "digest": "sha256:" + hashlib.sha256(content).hexdigest()}
                for index, (name, content) in enumerate(self.asset_bytes.items())]

    def replace_public(self, name, content, update_metadata=True):
        self.asset_bytes[name] = content
        if update_metadata:
            asset = next(item for item in self.release_assets if item["name"] == name)
            asset.update(size=len(content), digest="sha256:" + hashlib.sha256(content).hexdigest())

    def refresh_archive(self):
        content = io.BytesIO()
        with zipfile.ZipFile(content, "w") as archive:
            for name, payload in self.archive_payloads.items():
                archive.writestr(name, payload)
        self.archive = content.getvalue()
        signed = {
            "id": 99, "name": f"signed-release-{SHA}-attempt-1", "expired": False,
            "digest": "sha256:" + hashlib.sha256(self.archive).hexdigest(),
            "workflow_run": {"id": 20, "head_sha": SHA},
        }
        evidence_content = io.BytesIO()
        with zipfile.ZipFile(evidence_content, "w") as evidence:
            for name, payload in self.asset_bytes.items():
                evidence.writestr(name, payload)
        self.publication_archive = evidence_content.getvalue()
        publication = {
            "id": 100, "name": f"publication-evidence-{SHA}-attempt-1", "expired": False,
            "digest": "sha256:" + hashlib.sha256(self.publication_archive).hexdigest(),
            "workflow_run": {"id": 20, "head_sha": SHA},
        }
        self.artifacts = [signed, publication]

    def existing_public(self):
        self.public = True
        self.runs = {"validate.yml": [run_record("validate.yml", 10)],
                     "build.yml": [run_record("build.yml", 20)]}

    def asset_text(self, path):
        self.calls.append(("ASSET", path, None))
        identity = int(path.rsplit("/", 1)[-1])
        asset = next(item for item in self.release_assets if item["id"] == identity)
        return self.asset_bytes[asset["name"]].decode("utf-8")

    def download(self, repository, artifact_id, destination, timeout):
        if repository != REPOSITORY or artifact_id not in (99, 100):
            raise AssertionError("Unexpected original artifact identity")
        self.calls.append(("DOWNLOAD", artifact_id, None))
        destination.write_bytes(self.archive if artifact_id == 99 else self.publication_archive)
        if self.after_download:
            self.after_download(self)

    def get(self, path, params=None):
        self.calls.append(("GET", path, copy.deepcopy(params)))
        if path.startswith(BASE + "/git/ref/heads/"):
            branch = unquote(path.split("/git/ref/heads/", 1)[1])
            return {"ref": "refs/heads/" + branch,
                    "object": {"type": "commit", "sha": self.refs[branch]}}
        if path == BASE + "/actions/runs/20/artifacts":
            return {"total_count": len(self.artifacts), "artifacts": copy.deepcopy(self.artifacts)}
        for filename, records in self.runs.items():
            root = BASE + "/actions/workflows/" + filename
            if path == root:
                return {"id": 41 if filename == "validate.yml" else 42,
                        "path": ".github/workflows/" + filename}
            if path == root + "/runs":
                records = [] if self.hide_new_runs else records
                if "head_sha" in (params or {}):
                    records = [run for run in records if run.get("head_sha") == params["head_sha"]]
                total = len(records)
                page = params.get("page", 1)
                per_page = params.get("per_page", 100)
                start = (page - 1) * per_page
                return {"total_count": total,
                        "workflow_runs": copy.deepcopy(records[start:start + per_page])}
            for run in records:
                run_path = BASE + f"/actions/runs/{run['id']}"
                if path == run_path:
                    return copy.deepcopy(run)
                if path == run_path + f"/attempts/{run['run_attempt']}/jobs":
                    required = ("regression", "runtime-emulator") if filename == "validate.yml" else ("build", "publish")
                    jobs = [{"id": index + 1, "name": name, "run_id": run["id"],
                             "run_attempt": run["run_attempt"], "head_sha": run["head_sha"],
                             "status": "completed", "conclusion": "success"}
                            for index, name in enumerate(required)]
                    if self.jobs_change:
                        self.jobs_change(filename, jobs)
                    return {"total_count": len(jobs), "jobs": jobs}
        raise AssertionError("Unexpected GET " + path)

    def request(self, method, path, payload=None, missing=False):
        self.calls.append((method, path, copy.deepcopy(payload)))
        if method == "POST" and path.endswith("/dispatches"):
            filename = path.split("/")[-2]
            self.dispatches.append((filename, copy.deepcopy(payload)))
            run_id = 10 if filename == "validate.yml" else 20
            record = run_record(filename, run_id)
            if self.dispatch_change:
                self.dispatch_change(filename, record)
            self.runs[filename].append(record)
            if filename == "build.yml" and record["conclusion"] == "success":
                self.public = True
            return None
        if method == "GET" and path == BASE + "/releases/tags/" + TAG:
            return ({"id": 77, "tag_name": TAG, "draft": False,
                     "prerelease": self.release_prerelease,
                     "body": self.release_body}
                    if self.public else None)
        if method == "GET" and path == BASE + "/releases/latest":
            return copy.deepcopy(self.latest)
        if method == "GET" and path == BASE + "/git/ref/tags/" + TAG:
            return {"ref": "refs/tags/" + TAG, "object": {"type": "commit", "sha": self.tag_sha}}
        if method == "GET" and urlsplit(path).path == BASE + "/releases/77/assets":
            return copy.deepcopy(self.release_assets)
        raise AssertionError("Unexpected request " + method + " " + path)

    def push(self, repository, sha, branch, timeout):
        if (repository, sha, branch) != (REPOSITORY, SHA, BASE_BRANCH):
            raise AssertionError("Wrong fast-forward target")
        self.calls.append(("PUSH", branch, sha))
        self.refs[branch] = sha
        if self.after_push:
            self.after_push(self)


class UpstreamReleaseCompletionTests(unittest.TestCase):
    def setUp(self):
        self.api = FakeApi()
        self.clock = FakeClock()
        self.deadline = completion.Deadline(100, self.clock.clock, self.clock.sleep)
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.root = Path(self.folder.name)
        self.root.joinpath("app").mkdir()
        self.root.joinpath("app/build.gradle.kts").write_text(
            f'versionCode = 82\nversionName = "{VERSION}"\n', encoding="utf-8")
        self.root.joinpath("upstream.lock.properties").write_text(
            "schemaVersion=1\nrepository=yetone/magpie\ntag=v0.1.7000\n"
            f"revision={UPSTREAM_REVISION}\nversion=0.1.7000\ngoVersion=1.26.1\n"
            "coreVersion=0.1.7000-androidhost.4\ncoreSuffix=-androidhost.4\n", encoding="utf-8")

    def complete(self, base_branch=BASE_BRANCH, base_sha=BASE_SHA):
        self.result = completion.complete_release(
            self.api, REPOSITORY, base_branch, base_sha, CANDIDATE, SHA,
            VERSION, self.deadline, push=self.api.push, root=self.root, download=self.api.download)
        return self.result["outcome"]

    def assert_no_build(self):
        self.assertFalse(any(name == "build.yml" for name, _ in self.api.dispatches))

    def assert_public_rejected(self):
        with self.assertRaises((completion.CompletionError, completion.gate.ValidationError,
                                completion.publisher.PublicationError)):
            self.complete()
        self.assertEqual(BASE_SHA, self.api.refs[BASE_BRANCH])
        self.assertEqual([], self.api.dispatches)
        self.assertFalse(any(method == "PUSH" for method, _, _ in self.api.calls))

    def test_validates_before_fast_forward_and_publishes_exact_candidate(self):
        self.assertIn("published after", self.complete())
        self.assertEqual(SHA, self.api.refs[BASE_BRANCH])
        self.assertEqual(["validate.yml", "build.yml"], [name for name, _ in self.api.dispatches])
        build = self.api.dispatches[1][1]
        self.assertEqual(CANDIDATE, build["ref"])
        self.assertEqual({"publish_release": "true", "latest_mode": "auto",
                          "prerelease_release": "true",
                          "upstream_auto_release": "true", "upstream_base_branch": BASE_BRANCH}, build["inputs"])
        self.assertEqual({"id": 88, "tag_name": "v0.1.80-stable", "draft": False, "prerelease": False},
                         self.api.latest)
        pushed = next(index for index, call in enumerate(self.api.calls) if call[0] == "PUSH")
        validated = [index for index, call in enumerate(self.api.calls)
                     if call[0] == "GET" and "/attempts/1/jobs" in call[1]]
        self.assertTrue(any(index < pushed for index in validated))
        self.assertEqual(f"https://github.com/{REPOSITORY}/actions/runs/10/attempts/1",
                         self.result["validation_url"])
        self.assertEqual(f"https://github.com/{REPOSITORY}/actions/runs/20/attempts/1",
                         self.result["build_url"])

    def test_existing_history_is_not_mistaken_for_new_dispatch(self):
        old = run_record("validate.yml", 9)
        self.api.runs["validate.yml"].append(old)
        self.assertIn("published after", self.complete())
        jobs = [path for method, path, _ in self.api.calls if method == "GET" and "/jobs" in path]
        self.assertNotIn(BASE + "/actions/runs/9/attempts/1/jobs", jobs)

    def test_failed_validation_stops_before_maintenance_push(self):
        def fail(filename, run):
            if filename == "validate.yml":
                run["conclusion"] = "failure"
        self.api.dispatch_change = fail
        with self.assertRaises(completion.CompletionError):
            self.complete()
        self.assertEqual(BASE_SHA, self.api.refs[BASE_BRANCH])
        self.assert_no_build()

    def test_skipped_validation_job_cannot_advance_maintenance_branch(self):
        self.api.jobs_change = lambda filename, jobs: jobs[0].update(conclusion="skipped")
        with self.assertRaises(completion.CompletionError):
            self.complete()
        self.assertEqual(BASE_SHA, self.api.refs[BASE_BRANCH])
        self.assert_no_build()

    def test_wrong_candidate_commit_or_foreign_repository_cannot_satisfy_wait(self):
        for field, value in (("head_sha", "c" * 40),
                             ("head_repository", {"id": 99, "full_name": "foreign/repository"})):
            with self.subTest(field=field):
                self.setUp()
                self.api.dispatch_change = lambda filename, run: run.update({field: value})
                with self.assertRaisesRegex(completion.CompletionError, "timeout"):
                    self.complete()
                self.assertEqual(BASE_SHA, self.api.refs[BASE_BRANCH])
                self.assertTrue(all(seconds <= 20 for seconds in self.clock.pauses))

    def test_wrong_workflow_identity_is_rejected(self):
        self.api.dispatch_change = lambda filename, run: run.update(workflow_id=999)
        with self.assertRaisesRegex(completion.CompletionError, "identity"):
            self.complete()
        self.assert_no_build()

    def test_empty_run_list_times_out_without_repeated_dispatch(self):
        self.api.hide_new_runs = True
        with self.assertRaisesRegex(completion.CompletionError, "timeout"):
            self.complete()
        self.assertEqual(1, len(self.api.dispatches))
        self.assertEqual([20] * 5, self.clock.pauses)

    def test_base_or_candidate_drift_blocks_all_dispatches(self):
        for branch in (BASE_BRANCH, CANDIDATE):
            with self.subTest(branch=branch):
                self.setUp()
                self.api.refs[branch] = "c" * 40
                with self.assertRaises(completion.CompletionError):
                    self.complete()
                self.assertEqual([], self.api.dispatches)

    def test_base_drift_after_validation_prevents_fast_forward(self):
        def move_base(filename, run):
            self.api.refs[BASE_BRANCH] = "c" * 40
        self.api.dispatch_change = move_base
        with self.assertRaisesRegex(completion.CompletionError, "changed"):
            self.complete()
        self.assertFalse(any(method == "PUSH" for method, _, _ in self.api.calls))
        self.assert_no_build()

    def test_new_failed_validation_after_push_blocks_signed_publication(self):
        def failed_push_validation(api):
            run = run_record("validate.yml", 11, branch=BASE_BRANCH)
            run.update(event="push", conclusion="failure")
            api.runs["validate.yml"].append(run)
        self.api.after_push = failed_push_validation
        with self.assertRaisesRegex(completion.CompletionError, "Latest Validation failed"):
            self.complete()
        self.assertEqual(SHA, self.api.refs[BASE_BRANCH])
        self.assert_no_build()

    def test_skipped_publish_job_is_not_a_successful_release(self):
        def skip_publish(filename, jobs):
            if filename == "build.yml":
                jobs[1]["conclusion"] = "skipped"
        self.api.jobs_change = skip_publish
        with self.assertRaisesRegex(completion.CompletionError, "publish"):
            self.complete()

    def test_failed_signed_build_is_not_retried(self):
        def failed_build(filename, run):
            if filename == "build.yml":
                run["conclusion"] = "failure"
        self.api.dispatch_change = failed_build
        with self.assertRaises(completion.CompletionError):
            self.complete()
        self.assertEqual(1, sum(name == "build.yml" for name, _ in self.api.dispatches))
        self.assertFalse(self.api.public)

    def test_existing_public_release_repairs_base_without_rebuilding(self):
        self.api.existing_public()
        self.assertIn("already published", self.complete())
        self.assertEqual(SHA, self.api.refs[BASE_BRANCH])
        self.assertEqual([], self.api.dispatches)
        self.assertFalse(any(method in ("POST", "PATCH", "DELETE") for method, _, _ in self.api.calls))
        self.assertEqual("v0.1.80-stable", self.api.latest["tag_name"])

    def test_existing_stable_release_is_not_accepted_as_upstream_prerelease(self):
        self.api.existing_public()
        self.api.release_prerelease = False
        with self.assertRaisesRegex(completion.CompletionError, "invalid identity or state"):
            self.complete()
        self.assertEqual([], self.api.dispatches)

    def test_existing_public_release_and_advanced_base_is_read_only(self):
        self.api.existing_public()
        self.api.refs[BASE_BRANCH] = SHA
        self.assertIn("already published", self.complete())
        self.assertFalse(any(method == "PUSH" for method, _, _ in self.api.calls))

    def test_existing_public_release_with_incomplete_digest_stops_recovery(self):
        self.api.existing_public()
        self.api.release_assets[0]["digest"] = None
        with self.assertRaises(completion.CompletionError):
            self.complete()
        self.assertEqual(BASE_SHA, self.api.refs[BASE_BRANCH])

    def test_existing_public_tag_at_another_commit_is_never_repaired(self):
        self.api.existing_public()
        self.api.tag_sha = "c" * 40
        with self.assertRaises(completion.publisher.PublicationError):
            self.complete()
        self.assertEqual([], self.api.dispatches)
        self.assertEqual(BASE_SHA, self.api.refs[BASE_BRANCH])

    def test_existing_public_release_rejects_duplicate_or_empty_assets(self):
        for failure in ("duplicate", "empty"):
            with self.subTest(failure=failure):
                self.setUp()
                self.api.existing_public()
                if failure == "duplicate":
                    self.api.release_assets[1]["name"] = self.api.release_assets[0]["name"]
                else:
                    self.api.release_assets[0]["size"] = 0
                with self.assertRaises(completion.CompletionError):
                    self.complete()
                self.assertEqual(BASE_SHA, self.api.refs[BASE_BRANCH])

    def test_successful_build_without_release_is_rejected(self):
        original = self.api.request
        def no_release(method, path, payload=None, missing=False):
            result = original(method, path, payload, missing)
            if method == "POST" and "/build.yml/dispatches" in path:
                self.api.public = False
            return result
        self.api.request = no_release
        with self.assertRaisesRegex(completion.CompletionError, "without the expected public release"):
            self.complete()

    def test_retry_after_fast_forward_skips_another_push(self):
        self.api.refs[BASE_BRANCH] = SHA
        self.assertIn("published after", self.complete())
        self.assertFalse(any(method == "PUSH" for method, _, _ in self.api.calls))

    def test_recovery_on_maintenance_ref_can_finish_an_interrupted_signed_release(self):
        self.assertIn("published after", self.complete(base_branch=CANDIDATE, base_sha=SHA))
        self.assertFalse(any(method == "PUSH" for method, _, _ in self.api.calls))
        self.assertEqual(CANDIDATE, self.api.dispatches[1][1]["inputs"]["upstream_base_branch"])

    def test_recovery_on_maintenance_ref_preserves_an_existing_public_release(self):
        self.api.existing_public()
        self.assertIn("already published", self.complete(base_branch=CANDIDATE, base_sha=SHA))
        self.assertEqual([], self.api.dispatches)

    def test_recovery_on_maintenance_ref_requires_equal_base_and_candidate_sha(self):
        with self.assertRaisesRegex(completion.CompletionError, "matching commit identities"):
            self.complete(base_branch=CANDIDATE, base_sha=BASE_SHA)
        self.assertEqual([], self.api.dispatches)

    def test_summary_records_release_validation_and_build_links(self):
        self.complete()
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "summary.md"
            completion.write_summary(self.result, path)
            text = path.read_text(encoding="utf-8")
        for field in ("release_url", "validation_url", "build_url"):
            self.assertIn(self.result[field], text)

    def test_public_recovery_uses_verified_links_instead_of_release_notes(self):
        self.api.existing_public()
        root = f"https://github.com/{REPOSITORY}/actions/runs/"
        self.api.release_body = (f"[构建流程]({root}80) · "
                                 f"[同提交验证结果（具体 attempt）]({root}70/attempts/2)")
        self.complete()
        self.assertEqual(root + "20/attempts/1", self.result["build_url"])
        self.assertEqual(root + "10/attempts/1", self.result["validation_url"])

    def test_public_release_without_validation_history_cannot_advance_base(self):
        self.api.public = True
        self.assert_public_rejected()

    def test_public_release_without_signed_build_history_cannot_advance_base(self):
        self.api.existing_public()
        self.api.runs["build.yml"] = []
        self.assert_public_rejected()

    def test_foreign_build_cannot_supply_public_release_evidence(self):
        self.api.existing_public()
        self.api.runs["build.yml"][0]["head_repository"] = {"id": 99, "full_name": "foreign/repository"}
        self.assert_public_rejected()

    def test_new_failed_or_pending_signed_attempt_never_falls_back_to_old_success(self):
        for status, conclusion in (("completed", "failure"), ("in_progress", None)):
            with self.subTest(status=status):
                self.setUp()
                self.api.existing_public()
                run = run_record("build.yml", 21)
                run.update(status=status, conclusion=conclusion)
                self.api.runs["build.yml"].append(run)
                self.assert_public_rejected()

    def test_public_recovery_requires_both_signed_build_jobs_to_execute(self):
        for name in ("build", "publish"):
            with self.subTest(name=name):
                self.setUp()
                self.api.existing_public()
                def skip_job(filename, jobs):
                    if filename == "build.yml":
                        next(job for job in jobs if job["name"] == name)["conclusion"] = "skipped"
                self.api.jobs_change = skip_job
                self.assert_public_rejected()

    def test_public_checksum_must_name_and_hash_the_exact_apk(self):
        apk = f"magpie-mobile-{VERSION}.apk"
        for change in ("hash", "filename"):
            with self.subTest(change=change):
                self.setUp()
                self.api.existing_public()
                original = self.api.asset_bytes[apk + ".sha256"]
                content = (("0" * 64 + "  " + apk + "\n").encode() if change == "hash"
                           else original.replace(apk.encode(), b"different.apk"))
                self.api.replace_public(apk + ".sha256", content)
                self.assert_public_rejected()

    def test_changed_public_text_must_match_its_real_api_digest(self):
        for name in ("build-info.txt", f"magpie-mobile-{VERSION}.apk.sha256"):
            with self.subTest(name=name):
                self.setUp()
                self.api.existing_public()
                original = self.api.asset_bytes[name]
                content = (original.replace(b"VersionCode: 82", b"VersionCode: 83")
                           if name == "build-info.txt"
                           else (b"0" if original[:1] != b"0" else b"1") + original[1:])
                self.api.replace_public(name, content, update_metadata=False)
                self.assert_public_rejected()

    def test_public_build_info_must_match_source_and_verified_run_identities(self):
        replacements = (
            (f"Commit: {SHA}", f"Commit: {BASE_SHA}"),
            (f"VersionName: {VERSION}", "VersionName: 0.1.82-upstream-v0.1.7000"),
            ("VersionCode: 82", "VersionCode: 83"),
            ("UpstreamTag: v0.1.7000", "UpstreamTag: v0.1.7001"),
            (f"UpstreamRevision: {UPSTREAM_REVISION}", f"UpstreamRevision: {BASE_SHA}"),
            ("CoreVersion: 0.1.7000-androidhost.4", "CoreVersion: 0.1.7001-androidhost.4"),
            ("Package: cc.fplj.magpiemobile", "Package: another.package"),
            ("actions/runs/20/attempts/1", "actions/runs/21/attempts/1"),
            ("actions/runs/20/attempts/1", "actions/runs/20/attempts/2"),
            ("actions/runs/10/attempts/1", "actions/runs/10/attempts/2"),
            ("Validation attempt: 1", "Validation attempt: 2"),
            ("ReleaseChannel: prerelease", "ReleaseChannel: stable"),
            ("Publication: automatic upstream release", "Publication: manual release"),
        )
        for before, after in replacements:
            with self.subTest(field=before):
                self.setUp()
                self.api.existing_public()
                content = self.api.asset_bytes["build-info.txt"].replace(before.encode(), after.encode())
                self.api.replace_public("build-info.txt", content)
                self.assert_public_rejected()

    def test_public_build_info_must_match_exact_publication_evidence_bytes(self):
        self.api.existing_public()
        content = self.api.asset_bytes["build-info.txt"] + b"Additional: changed after publication\n"
        self.api.replace_public("build-info.txt", content)
        self.assert_public_rejected()

    def test_publication_evidence_requires_exact_selected_attempt_and_artifact_provenance(self):
        for failure in ("missing", "expired", "duplicate", "attempt", "foreign-run", "foreign-sha", "digest"):
            with self.subTest(failure=failure):
                self.setUp()
                self.api.existing_public()
                evidence = self.api.artifacts[1]
                if failure == "missing":
                    self.api.artifacts.pop()
                elif failure == "expired":
                    evidence["expired"] = True
                elif failure == "duplicate":
                    self.api.artifacts.append({**evidence, "id": 101})
                elif failure == "attempt":
                    evidence["name"] = f"publication-evidence-{SHA}-attempt-2"
                elif failure == "foreign-run":
                    evidence["workflow_run"]["id"] = 21
                elif failure == "foreign-sha":
                    evidence["workflow_run"]["head_sha"] = BASE_SHA
                else:
                    evidence["digest"] = "sha256:" + "0" * 64
                self.assert_public_rejected()

    def test_replacing_apk_and_checksum_together_still_requires_original_signed_artifact(self):
        self.api.existing_public()
        apk = f"magpie-mobile-{VERSION}.apk"
        replacement = b"unrelated APK with a self-consistent checksum"
        self.api.replace_public(apk, replacement)
        self.api.replace_public(apk + ".sha256", (hashlib.sha256(replacement).hexdigest() + "  " + apk + "\n").encode())
        self.assert_public_rejected()

    def test_public_core_info_must_match_original_signed_artifact(self):
        self.api.existing_public()
        self.api.replace_public("mobile-core-build-info.txt", b"unrelated core evidence\n")
        self.assert_public_rejected()

    def test_missing_expired_duplicate_or_foreign_original_artifact_fails_closed(self):
        for failure in ("missing", "expired", "duplicate", "foreign", "attempt"):
            with self.subTest(failure=failure):
                self.setUp()
                self.api.existing_public()
                if failure == "missing":
                    self.api.artifacts = []
                elif failure == "expired":
                    self.api.artifacts[0]["expired"] = True
                elif failure == "duplicate":
                    self.api.artifacts.append({**self.api.artifacts[0], "id": 100})
                elif failure == "attempt":
                    self.api.artifacts[0]["name"] = f"signed-release-{SHA}-attempt-2"
                else:
                    self.api.artifacts[0]["workflow_run"]["head_sha"] = BASE_SHA
                self.assert_public_rejected()

    def test_original_artifact_download_error_cannot_advance_base(self):
        self.api.existing_public()
        def unavailable(*args):
            raise completion.CompletionError("Original artifact unavailable")
        self.api.download = unavailable
        self.assert_public_rejected()

    def test_original_archive_bytes_must_match_actions_digest(self):
        self.api.existing_public()
        self.api.archive += b"changed archive bytes"
        self.assert_public_rejected()

    def test_original_archive_must_record_the_fixed_signing_certificate(self):
        self.api.existing_public()
        self.api.archive_payloads["build-tmp/apk-signature.txt"] = b"PASS: another certificate\n"
        self.api.refresh_archive()
        self.assert_public_rejected()

    def test_original_archive_must_contain_the_actual_apk_and_core_info(self):
        for entry in ("app/build/outputs/apk/release/app-release.apk", "build-tmp/mobile-core-build-info.txt"):
            with self.subTest(entry=entry):
                self.setUp()
                self.api.existing_public()
                del self.api.archive_payloads[entry]
                self.api.refresh_archive()
                self.assert_public_rejected()

    def test_public_release_changes_during_artifact_download_cannot_advance_base(self):
        for failure in ("tag", "withdrawn", "asset", "channel", "latest"):
            with self.subTest(failure=failure):
                self.setUp()
                self.api.existing_public()
                def change(api):
                    if failure == "tag":
                        api.tag_sha = BASE_SHA
                    elif failure == "withdrawn":
                        api.public = False
                    elif failure == "asset":
                        api.release_assets[0]["id"] = 88
                    elif failure == "channel":
                        api.release_prerelease = False
                    else:
                        api.latest["tag_name"] = "v0.1.81-new-stable"
                self.api.after_download = change
                self.assert_public_rejected()

    def test_new_validation_attempt_during_original_download_cannot_advance_base(self):
        self.api.existing_public()
        self.api.after_download = lambda api: api.runs["validate.yml"][0].update(run_attempt=2)
        self.assert_public_rejected()

    def test_new_signed_build_during_original_download_cannot_advance_base(self):
        self.api.existing_public()
        self.api.after_download = lambda api: api.runs["build.yml"].append(run_record("build.yml", 21))
        self.assert_public_rejected()

    def test_original_artifact_download_writes_binary_to_file_without_exposing_response(self):
        with tempfile.TemporaryDirectory() as folder:
            archive = Path(folder) / "artifact.zip"
            with patch.object(completion.subprocess, "run", return_value=subprocess.CompletedProcess([], 0)) as execute:
                completion.download_signed_artifact(REPOSITORY, 99, archive, 50)
        self.assertEqual(["gh", "api", "--allow-escape-sequences", "--method", "GET",
                          BASE + "/actions/artifacts/99/zip"], execute.call_args.args[0])
        self.assertNotEqual(subprocess.PIPE, execute.call_args.kwargs["stdout"])
        self.assertEqual(subprocess.PIPE, execute.call_args.kwargs["stderr"])
        self.assertEqual(50, execute.call_args.kwargs["timeout"])

    def test_fast_forward_never_uses_force_or_an_implicit_remote(self):
        with patch.object(completion.subprocess, "run", return_value=subprocess.CompletedProcess([], 0)) as execute:
            completion.push_candidate(REPOSITORY, SHA, BASE_BRANCH, 50)
        command = execute.call_args.args[0]
        self.assertEqual(["git", "push", "--porcelain", f"https://github.com/{REPOSITORY}.git",
                          f"{SHA}:refs/heads/{BASE_BRANCH}"], command)
        self.assertEqual(50, execute.call_args.kwargs["timeout"])

    def test_rejected_fast_forward_does_not_print_remote_error_details(self):
        with patch.object(completion.subprocess, "run", return_value=subprocess.CompletedProcess([], 1, "", "synthetic secret")):
            with self.assertRaises(completion.CompletionError) as caught:
                completion.push_candidate(REPOSITORY, SHA, BASE_BRANCH, 50)
        self.assertNotIn("synthetic secret", str(caught.exception))

    def test_api_request_timeout_is_limited_by_the_global_deadline(self):
        opener = Mock()
        timed = completion.TimedOpener(opener, self.deadline)
        self.clock.now = 95
        timed.open("request", timeout=120)
        opener.open.assert_called_once_with("request", timeout=5)


if __name__ == "__main__":
    unittest.main()

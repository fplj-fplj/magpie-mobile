#!/usr/bin/env python3
"""Offline API fixtures for serial upstream publication; execute only in Actions."""
import copy
import importlib.util
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import Mock, patch
from urllib.parse import unquote, urlsplit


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
        self.jobs_change = None
        self.dispatch_change = None
        self.after_push = None
        self.hide_new_runs = False
        self.tag_sha = SHA
        self.release_body = ""
        self.release_assets = self.assets()

    @staticmethod
    def assets():
        apk = f"magpie-mobile-{VERSION}.apk"
        return [{"id": index + 1, "name": name, "state": "uploaded", "size": 100,
                 "digest": "sha256:" + "a" * 64}
                for index, name in enumerate((apk, apk + ".sha256", "build-info.txt",
                                               "mobile-core-build-info.txt"))]

    def get(self, path, params=None):
        self.calls.append(("GET", path, copy.deepcopy(params)))
        if path.startswith(BASE + "/git/ref/heads/"):
            branch = unquote(path.split("/git/ref/heads/", 1)[1])
            return {"ref": "refs/heads/" + branch,
                    "object": {"type": "commit", "sha": self.refs[branch]}}
        for filename, records in self.runs.items():
            root = BASE + "/actions/workflows/" + filename
            if path == root:
                return {"id": 41 if filename == "validate.yml" else 42,
                        "path": ".github/workflows/" + filename}
            if path == root + "/runs":
                if "head_sha" in (params or {}):
                    raise AssertionError("Do not use GitHub's unreliable head_sha filter")
                records = [] if self.hide_new_runs else records
                return {"total_count": len(records), "workflow_runs": copy.deepcopy(records)}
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
            return ({"id": 77, "tag_name": TAG, "draft": False, "prerelease": False,
                     "body": self.release_body}
                    if self.public else None)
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

    def complete(self, base_branch=BASE_BRANCH, base_sha=BASE_SHA):
        self.result = completion.complete_release(
            self.api, REPOSITORY, base_branch, base_sha, CANDIDATE, SHA,
            VERSION, self.deadline, push=self.api.push)
        return self.result["outcome"]

    def assert_no_build(self):
        self.assertFalse(any(name == "build.yml" for name, _ in self.api.dispatches))

    def test_validates_before_fast_forward_and_publishes_exact_candidate(self):
        self.assertIn("published after", self.complete())
        self.assertEqual(SHA, self.api.refs[BASE_BRANCH])
        self.assertEqual(["validate.yml", "build.yml"], [name for name, _ in self.api.dispatches])
        build = self.api.dispatches[1][1]
        self.assertEqual(CANDIDATE, build["ref"])
        self.assertEqual({"publish_release": "true", "latest_mode": "auto",
                          "upstream_auto_release": "true", "upstream_base_branch": BASE_BRANCH}, build["inputs"])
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
        self.api.public = True
        self.assertIn("already published", self.complete())
        self.assertEqual(SHA, self.api.refs[BASE_BRANCH])
        self.assertEqual([], self.api.dispatches)
        self.assertFalse(any(method in ("POST", "PATCH", "DELETE") for method, _, _ in self.api.calls))

    def test_existing_public_release_and_advanced_base_is_read_only(self):
        self.api.public = True
        self.api.refs[BASE_BRANCH] = SHA
        self.assertIn("already published", self.complete())
        self.assertFalse(any(method == "PUSH" for method, _, _ in self.api.calls))

    def test_existing_public_release_with_incomplete_digest_stops_recovery(self):
        self.api.public = True
        self.api.release_assets[0]["digest"] = None
        with self.assertRaises(completion.CompletionError):
            self.complete()
        self.assertEqual(BASE_SHA, self.api.refs[BASE_BRANCH])

    def test_existing_public_tag_at_another_commit_is_never_repaired(self):
        self.api.public = True
        self.api.tag_sha = "c" * 40
        with self.assertRaises(completion.publisher.PublicationError):
            self.complete()
        self.assertEqual([], self.api.dispatches)
        self.assertEqual(BASE_SHA, self.api.refs[BASE_BRANCH])

    def test_existing_public_release_rejects_duplicate_or_empty_assets(self):
        for failure in ("duplicate", "empty"):
            with self.subTest(failure=failure):
                self.setUp()
                self.api.public = True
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
        self.api.public = True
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

    def test_public_recovery_retains_evidence_links_from_release_notes(self):
        self.api.public = True
        root = f"https://github.com/{REPOSITORY}/actions/runs/"
        self.api.release_body = (f"[构建流程]({root}80) · "
                                 f"[同提交验证结果（具体 attempt）]({root}70/attempts/2)")
        self.complete()
        self.assertEqual(root + "80", self.result["build_url"])
        self.assertEqual(root + "70/attempts/2", self.result["validation_url"])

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

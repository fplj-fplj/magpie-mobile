#!/usr/bin/env python3
"""Offline fixtures for assets, final Validation, and guarded Latest publication."""
import copy
import hashlib
import importlib.util
from io import BytesIO
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError, URLError
from urllib.parse import parse_qs, urlsplit


spec = importlib.util.spec_from_file_location(
    "release_publication", Path(__file__).with_name("publish-verified-release.py"))
publisher = importlib.util.module_from_spec(spec)
spec.loader.exec_module(publisher)
REPOSITORY, SHA, VERSION = "release-fixture/magpie-mobile", "a" * 40, "0.1.0-fixture"
BASE, TAG = "/repos/" + REPOSITORY, f"v{VERSION}-{SHA[:8]}"
AUTOMATIC_VERSION = "0.1.1-upstream-v0.1.6062"
MAINTENANCE_BRANCH, CANDIDATE_BRANCH = "android-maintenance", "upstream-sync/v0.1.6062"
_AUTO_LATEST = object()


class FakeApi:
    def __init__(self, expected, draft=None, existing=None, latest=_AUTO_LATEST, version=VERSION,
                 prerelease=False):
        self.expected = expected
        self.release_tag = f"v{version}-{SHA[:8]}"
        self.release = None if draft is None else {
            "id": 77, "tag_name": self.release_tag, "target_commitish": SHA, "draft": draft,
            "prerelease": prerelease, "name": "Keep this title", "body": "Keep these notes",
        }
        self.latest = (copy.deepcopy(self.release) if latest is _AUTO_LATEST and draft is False and not prerelease
                       else None if latest is _AUTO_LATEST else copy.deepcopy(latest))
        self.tag = {"type": "commit", "sha": SHA} if draft is not None else None
        self.assets = copy.deepcopy(existing or [])
        self.annotations, self.calls = {}, []
        self.fail_upload = self.corrupt_digest = None
        self.after_upload = None
        self.branches = {MAINTENANCE_BRANCH: SHA, CANDIDATE_BRANCH: SHA}
        self.latest_assets = [{"id": 901, "name": "build-info.txt", "state": "uploaded"}]
        self.latest_build_info = "VersionCode: 80\n"

    def request(self, method, path, payload=None, upload=None, missing=False):
        self.calls.append((method, path, copy.deepcopy(payload)))
        parsed = urlsplit(path)
        route = parsed.path
        if method == "GET":
            if route == BASE + "/releases/latest":
                return None if self.latest is None else copy.deepcopy(self.latest)
            if route == BASE + "/releases/tags/" + self.release_tag or route == BASE + "/releases/77":
                return copy.deepcopy(self.release)
            if route == BASE + "/git/ref/tags/" + self.release_tag:
                return None if self.tag is None else {"ref": "refs/tags/" + self.release_tag, "object": copy.deepcopy(self.tag)}
            if route.startswith(BASE + "/git/ref/heads/"):
                branch = parsed.path.split("/git/ref/heads/", 1)[1].replace("%2F", "/")
                return None if branch not in self.branches else {
                    "ref": "refs/heads/" + branch, "object": {"type": "commit", "sha": self.branches[branch]},
                }
            if route.startswith(BASE + "/git/tags/"):
                return {"object": copy.deepcopy(self.annotations[route.rsplit("/", 1)[1]])}
            if route == BASE + "/releases/77/assets":
                page = int(parse_qs(parsed.query)["page"][0])
                return copy.deepcopy(self.assets[(page - 1) * 100:page * 100])
            if route == BASE + "/releases/88/assets":
                page = int(parse_qs(parsed.query)["page"][0])
                return copy.deepcopy(self.latest_assets[(page - 1) * 100:page * 100])
        if method == "POST" and route == BASE + "/git/refs":
            if self.tag is not None:
                raise publisher.PublicationError("Reference already exists", 422)
            self.tag = {"type": "commit", "sha": payload["sha"]}
            return {"ref": payload["ref"], "object": copy.deepcopy(self.tag)}
        if method == "POST" and route == BASE + "/releases":
            if self.release is not None:
                raise AssertionError("A release must not be recreated on retry")
            if payload["draft"] is not True or payload["make_latest"] != "false":
                raise AssertionError("A new release must begin as a draft, never Latest")
            self.release = {"id": 77, **payload}
            return copy.deepcopy(self.release)
        if method == "POST" and route == BASE + "/releases/77/assets":
            if self.release["draft"] is not True:
                raise AssertionError("Must not upload to a public release")
            name = parse_qs(parsed.query)["name"][0]
            if self.fail_upload == name:
                raise publisher.PublicationError("Synthetic upload failure")
            content = Path(upload).read_bytes()
            item = {"id": max([asset["id"] for asset in self.assets] + [100]) + 1,
                    "name": name, "size": len(content), "state": "uploaded",
                    "digest": "sha256:" + hashlib.sha256(content).hexdigest()}
            if self.corrupt_digest == name:
                item["digest"] = "sha256:" + "0" * 64
            self.assets.append(item)
            if self.after_upload:
                self.after_upload(self)
            return copy.deepcopy(item)
        if method == "DELETE" and route.startswith(BASE + "/releases/assets/"):
            if self.release["draft"] is not True:
                raise AssertionError("Must not delete a public release asset")
            self.assets = [asset for asset in self.assets if asset["id"] != int(route.rsplit("/", 1)[1])]
            return None
        if method == "PATCH" and route == BASE + "/releases/77":
            if self.release["draft"] is not True:
                raise AssertionError("Must not change an existing public release")
            publisher.verify_assets(self.assets, self.expected)
            self.release.update(payload)
            if payload.get("make_latest") == "true":
                self.latest = copy.deepcopy(self.release)
            elif (self.latest is not None and self.latest.get("id") == self.release["id"]
                  and payload.get("prerelease") is False):
                self.latest = None
            return copy.deepcopy(self.release)
        raise AssertionError("Unexpected release API call: " + method + " " + path)

    def asset_text(self, path):
        self.calls.append(("GET", path, None))
        if path == BASE + "/releases/assets/901":
            return self.latest_build_info
        raise AssertionError("Unexpected release asset download: " + path)


class ReleasePublicationTest(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.root = Path(self.folder.name)
        apk = self.root / f"magpie-mobile-{VERSION}.apk"
        apk.write_bytes(b"synthetic signed APK")
        apk.with_name(apk.name + ".sha256").write_text(hashlib.sha256(apk.read_bytes()).hexdigest() + "  " + apk.name + "\n")
        self.root.joinpath("build-info.txt").write_text("verified build evidence")
        core = self.root / "release-artifacts/build-tmp/mobile-core-build-info.txt"
        core.parent.mkdir(parents=True)
        core.write_text("fixed core evidence")
        self.expected = publisher.collect_assets(VERSION, self.root)
        self.validation_calls = 0
        self.validation_result = {"run_id": 10, "attempt": 1}
        self.validation_error = None

    def assets(self):
        return [{"id": index + 1, "name": name, "size": asset["size"],
                 "digest": asset["digest"], "state": "uploaded"}
                for index, (name, asset) in enumerate(self.expected.items())]

    def validation(self):
        self.validation_calls += 1
        if self.validation_error is not None:
            raise self.validation_error
        return copy.deepcopy(self.validation_result)

    def publish(self, api, make_latest=None, prerelease=False):
        return publisher.publish_release(
            api, REPOSITORY, SHA, VERSION, "verified notes", self.expected,
            expected_validation=(10, 1), validation_check=self.validation,
            make_latest=make_latest, prerelease=prerelease)

    def prepare_automatic_metadata(self):
        apk = self.root / f"magpie-mobile-{AUTOMATIC_VERSION}.apk"
        apk.write_bytes(b"synthetic automatically signed APK")
        apk.with_name(apk.name + ".sha256").write_text(
            hashlib.sha256(apk.read_bytes()).hexdigest() + "  " + apk.name + "\n")
        gradle = self.root / "app/build.gradle.kts"
        gradle.parent.mkdir()
        gradle.write_text(f'android {{\n    versionCode = 82\n    versionName = "{AUTOMATIC_VERSION}"\n}}\n')
        self.root.joinpath("upstream.lock.properties").write_text(
            "schemaVersion=1\nrepository=yetone/magpie\ntag=v0.1.6062\nrevision=" + "c" * 40 +
            "\nversion=0.1.6062\ngoVersion=1.26.8\ncoreVersion=0.1.6062-androidhost.4\ncoreSuffix=-androidhost.4\n")
        self.root.joinpath("build-info.txt").write_text(
            f"VersionName: {AUTOMATIC_VERSION}\nVersionCode: 82\nCoreVersion: 0.1.6062-androidhost.4\n"
            "UpstreamTag: v0.1.6062\nUpstreamRevision: " + "c" * 40 +
            f"\nCommit: {SHA}\nSource: yetone/magpie\n")
        self.expected = publisher.collect_assets(AUTOMATIC_VERSION, self.root)

    def automatic_api(self, **options):
        options.setdefault("latest", {
            "id": 88, "tag_name": "v0.1.0-older-release", "draft": False, "prerelease": False,
        })
        return FakeApi(self.expected, version=AUTOMATIC_VERSION, **options)

    def publish_automatically(self, api, make_latest=None, prerelease=False):
        guard = publisher.automatic_release_guard(
            api, REPOSITORY, SHA, AUTOMATIC_VERSION, self.expected,
            base_branch=MAINTENANCE_BRANCH, candidate_branch=CANDIDATE_BRANCH,
            prerelease=prerelease, root=self.root)
        return publisher.publish_release(
            api, REPOSITORY, SHA, AUTOMATIC_VERSION, "automatic notes", self.expected,
            expected_validation=(10, 1), validation_check=self.validation,
            make_latest=make_latest, automatic_guard=guard, prerelease=prerelease)

    def assert_no_mutation(self, api):
        self.assertTrue(all(method == "GET" for method, _, _ in api.calls))

    def assert_not_published(self, api):
        self.assertFalse(any(method == "PATCH" for method, _, _ in api.calls))

    def test_new_release_stays_draft_until_four_assets_are_verified(self):
        api = FakeApi(self.expected)
        self.assertEqual(TAG, self.publish(api)[0])
        self.assertFalse(api.release["draft"])
        self.assertFalse(api.release["prerelease"])
        self.assertEqual("true", api.release["make_latest"])
        self.assertEqual(1, self.validation_calls)
        last_upload = max(index for index, (method, path, _) in enumerate(api.calls)
                          if method == "POST" and "/assets?" in path)
        publication = next(index for index, (method, _, _) in enumerate(api.calls) if method == "PATCH")
        self.assertTrue(any(method == "GET" and "/assets?" in path
                            for method, path, _ in api.calls[last_upload + 1:publication]))

    def test_prerelease_is_marked_before_and_after_publication_without_changing_latest(self):
        latest = {"id": 88, "tag_name": "v9.9.9-stable", "draft": False, "prerelease": False}
        api = FakeApi(self.expected, latest=latest)
        self.assertEqual(TAG, self.publish(api, prerelease=True)[0])
        self.assertFalse(api.release["draft"])
        self.assertTrue(api.release["prerelease"])
        self.assertEqual("false", api.release["make_latest"])
        self.assertEqual(latest, api.latest)
        create = next(payload for method, path, payload in api.calls
                      if method == "POST" and path == BASE + "/releases")
        publish = next(payload for method, path, payload in api.calls
                       if method == "PATCH" and path == BASE + "/releases/77")
        self.assertTrue(create["draft"] and create["prerelease"])
        self.assertFalse(publish["draft"])
        self.assertTrue(publish["prerelease"])
        self.assertEqual("false", publish["make_latest"])

    def test_prerelease_does_not_require_an_existing_latest(self):
        api = FakeApi(self.expected, latest=None)
        self.publish(api, prerelease=True)
        self.assertTrue(api.release["prerelease"])
        self.assertIsNone(api.latest)

    def test_prerelease_rejects_latest_override_before_mutation(self):
        api = FakeApi(self.expected)
        with self.assertRaisesRegex(publisher.PublicationError, "cannot be made Latest"):
            self.publish(api, make_latest=True, prerelease=True)
        self.assert_no_mutation(api)

    def test_final_validation_runs_after_uploads_and_immediately_before_publication(self):
        api = FakeApi(self.expected)
        validation_ids = []
        api_calls_before_validation = []

        def validation():
            self.assertTrue(any(method == "POST" and "/assets?" in path
                                for method, path, _ in api.calls))
            self.assertFalse(any(method == "PATCH" for method, _, _ in api.calls))
            validation_ids.append((10, 1))
            api_calls_before_validation.append(len(api.calls))
            return {"run_id": 10, "attempt": 1}

        publisher.publish_release(
            api, REPOSITORY, SHA, VERSION, "verified notes", self.expected,
            expected_validation=(10, 1), validation_check=validation)
        self.assertEqual([(10, 1)], validation_ids)
        publication = next(index for index, (method, _, _) in enumerate(api.calls)
                           if method == "PATCH")
        self.assertEqual(api_calls_before_validation, [publication])

    def test_changed_or_failed_final_validation_leaves_release_as_draft(self):
        cases = (
            ({"run_id": 11, "attempt": 1}, None),
            (None, publisher.validation_gate.ValidationError("new Validation failed")),
        )
        for result, error in cases:
            with self.subTest(result=result, error=type(error).__name__ if error else None):
                self.validation_calls = 0
                self.validation_result = result
                self.validation_error = error
                api = FakeApi(self.expected)
                with self.assertRaises(publisher.PublicationError):
                    self.publish(api)
                self.assertTrue(api.release["draft"])
                self.assert_not_published(api)
                self.assertEqual(1, self.validation_calls)

    def test_older_recovery_never_replaces_current_latest(self):
        newer_latest = {
            "id": 88, "tag_name": "v0.1.1-newer-release", "draft": False,
            "prerelease": False,
        }
        api = FakeApi(self.expected, latest=newer_latest)
        self.publish(api)
        self.assertEqual("false", api.release["make_latest"])
        self.assertEqual(newer_latest, api.latest)
        self.assertEqual(1, self.validation_calls)

    def test_concurrent_latest_change_during_upload_keeps_candidate_draft(self):
        api = FakeApi(self.expected)
        api.after_upload = lambda peer: setattr(peer, "latest", {
            "id": 88, "tag_name": "v0.1.1-newer-release", "draft": False,
            "prerelease": False,
        })
        with self.assertRaisesRegex(publisher.PublicationError, "Latest changed"):
            self.publish(api)
        self.assertTrue(api.release["draft"])
        self.assert_not_published(api)

    def test_prerelease_latest_change_during_final_validation_keeps_candidate_draft(self):
        latest = {"id": 88, "tag_name": "v0.1.0-stable", "draft": False, "prerelease": False}
        api = FakeApi(self.expected, latest=latest)

        def change_latest():
            api.latest = {"id": 89, "tag_name": "v0.1.1-stable", "draft": False, "prerelease": False}
            return {"run_id": 10, "attempt": 1}

        with patch.object(self, "validation", side_effect=change_latest):
            with self.assertRaisesRegex(publisher.PublicationError, "Latest release"):
                self.publish(api, prerelease=True)
        self.assertTrue(api.release["draft"])
        self.assert_not_published(api)

    def test_explicit_latest_override_is_passed_through(self):
        newer_latest = {
            "id": 88, "tag_name": "v9.9.9-newer-release", "draft": False,
            "prerelease": False,
        }
        api = FakeApi(self.expected, latest=newer_latest)
        self.publish(api, make_latest=True)
        self.assertEqual("true", api.release["make_latest"])
        self.assertEqual(api.release, api.latest)

    def test_keep_current_requires_an_existing_latest(self):
        api = FakeApi(self.expected, latest=None)
        with self.assertRaises(publisher.PublicationError):
            self.publish(api, make_latest=False)
        self.assertTrue(all(method == "GET" for method, _, _ in api.calls))

    def test_equal_version_at_different_commit_does_not_replace_latest(self):
        equal_latest = {
            "id": 88, "tag_name": "v0.1.0-existing", "draft": False,
            "prerelease": False,
        }
        api = FakeApi(self.expected, latest=equal_latest)
        self.publish(api)
        self.assertEqual("false", api.release["make_latest"])
        self.assertEqual(equal_latest, api.latest)

    def test_validation_url_identity_is_exact(self):
        url = f"https://github.com/{REPOSITORY}/actions/runs/123/attempts/2"
        self.assertEqual((123, 2), publisher.validation_url_identity(url, REPOSITORY))
        for invalid in (
                url + "/extra",
                url.replace("github.com", "example.com"),
                f"https://github.com/another/repo/actions/runs/123/attempts/2"):
            with self.subTest(url=invalid), self.assertRaises(publisher.PublicationError):
                publisher.validation_url_identity(invalid, REPOSITORY)

    def test_partial_upload_leaves_draft_and_retry_reuses_matching_assets(self):
        api = FakeApi(self.expected)
        api.fail_upload = list(self.expected)[1]
        with self.assertRaises(publisher.PublicationError):
            self.publish(api)
        self.assertTrue(api.release["draft"])
        self.assertEqual(1, len(api.assets))
        self.assert_not_published(api)
        api.fail_upload, api.calls = None, []
        self.publish(api)
        uploads = [path for method, path, _ in api.calls if method == "POST" and "/assets?" in path]
        self.assertEqual(3, len(uploads))
        self.assertFalse(any(method == "DELETE" for method, _, _ in api.calls))

    def test_digest_mismatch_blocks_publication_then_only_draft_asset_is_replaced(self):
        api = FakeApi(self.expected, draft=True, existing=self.assets())
        api.assets[0]["digest"] = None
        self.publish(api)
        self.assertEqual(1, sum(method == "DELETE" for method, _, _ in api.calls))
        api = FakeApi(self.expected)
        api.corrupt_digest = list(self.expected)[0]
        with self.assertRaises(publisher.PublicationError):
            self.publish(api)
        self.assertTrue(api.release["draft"])
        self.assert_not_published(api)

    def test_existing_public_identical_release_is_read_only_idempotent_success(self):
        api = FakeApi(self.expected, draft=False, existing=self.assets())
        before = copy.deepcopy(api.release)
        self.assertIn("left unchanged", self.publish(api)[1])
        self.assertEqual(before, api.release)
        self.assert_no_mutation(api)
        self.assertEqual(1, self.validation_calls)

    def test_public_idempotent_path_requires_non_prerelease_and_expected_latest_state(self):
        cases = []

        prerelease = FakeApi(self.expected, draft=False, existing=self.assets())
        prerelease.release["prerelease"] = True
        cases.append(prerelease)

        not_latest = FakeApi(self.expected, draft=False, existing=self.assets(), latest=None)
        cases.append(not_latest)

        for api in cases:
            with self.subTest(pre=api.release["prerelease"], latest=api.latest):
                with self.assertRaises(publisher.PublicationError):
                    self.publish(api)
                self.assert_no_mutation(api)

    def test_public_prerelease_idempotence_requires_matching_channel_and_preserved_latest(self):
        latest = {"id": 88, "tag_name": "v1.2.3-stable", "draft": False, "prerelease": False}
        api = FakeApi(self.expected, draft=False, existing=self.assets(), latest=latest, prerelease=True)
        before = copy.deepcopy(api.release)
        self.assertIn("left unchanged", self.publish(api, prerelease=True)[1])
        self.assertEqual(before, api.release)
        self.assertEqual(latest, api.latest)
        self.assert_no_mutation(api)

        mismatch = FakeApi(self.expected, draft=False, existing=self.assets(), latest=latest)
        with self.assertRaisesRegex(publisher.PublicationError, "channel"):
            self.publish(mismatch, prerelease=True)
        self.assert_no_mutation(mismatch)

    def test_draft_channel_must_match_requested_channel_before_changes(self):
        api = FakeApi(self.expected, draft=True, existing=self.assets())
        with self.assertRaisesRegex(publisher.PublicationError, "channel"):
            self.publish(api, prerelease=True)
        self.assert_no_mutation(api)

    def test_public_asset_missing_extra_wrong_name_size_digest_or_state_refuses_changes(self):
        for problem in ("missing", "extra", "name", "size", "digest", "state"):
            with self.subTest(problem=problem):
                assets = self.assets()
                if problem == "missing":
                    assets.pop()
                elif problem == "extra":
                    assets.append({**assets[0], "id": 99, "name": "unexpected.txt"})
                else:
                    assets[0][problem] = 0 if problem == "size" else "different"
                api = FakeApi(self.expected, draft=False, existing=assets)
                with self.assertRaises(publisher.PublicationError):
                    self.publish(api)
                self.assert_no_mutation(api)

    def test_wrong_commit_tag_is_never_moved_for_new_draft_or_public_release(self):
        for draft in (None, True, False):
            with self.subTest(draft=draft):
                api = FakeApi(self.expected, draft=draft, existing=self.assets())
                api.tag = {"type": "commit", "sha": "b" * 40}
                with self.assertRaises(publisher.PublicationError):
                    self.publish(api)
                self.assert_no_mutation(api)

    def test_annotated_tag_resolves_to_expected_commit(self):
        api = FakeApi(self.expected, draft=True, existing=self.assets())
        api.tag = {"type": "tag", "sha": "b" * 40}
        api.annotations["b" * 40] = {"type": "commit", "sha": SHA}
        self.publish(api)

    def test_missing_public_tag_or_foreign_pending_draft_target_is_not_repaired(self):
        for draft in (False, True):
            with self.subTest(draft=draft):
                api = FakeApi(self.expected, draft=draft, existing=self.assets())
                api.tag = None
                api.release["target_commitish"] = "b" * 40
                with self.assertRaises(publisher.PublicationError):
                    self.publish(api)
                self.assert_no_mutation(api)

    def test_external_publication_or_retag_during_upload_blocks_later_mutations(self):
        for change in ("public", "tag"):
            with self.subTest(change=change):
                api = FakeApi(self.expected)
                def external_change(current):
                    if change == "public":
                        current.release["draft"] = False
                    else:
                        current.tag = {"type": "commit", "sha": "b" * 40}
                api.after_upload = external_change
                with self.assertRaises(publisher.PublicationError):
                    self.publish(api)
                self.assert_not_published(api)
                if change == "public":
                    self.assertEqual(1, len(api.assets))

    def test_unexpected_draft_assets_are_not_automatically_deleted(self):
        api = FakeApi(self.expected, draft=True, existing=[{**self.assets()[0], "name": "keep.txt"}])
        with self.assertRaises(publisher.PublicationError):
            self.publish(api)
        self.assert_no_mutation(api)

    def test_invalid_local_checksum_prevents_publication(self):
        self.root.joinpath(f"magpie-mobile-{VERSION}.apk.sha256").write_text("not the APK hash")
        with self.assertRaises(publisher.PublicationError):
            publisher.collect_assets(VERSION, self.root)

    def test_only_four_fixed_artifact_names_are_accepted(self):
        api = FakeApi(self.expected)
        for original in (list(self.expected)[0], "build-info.txt"):
            with self.subTest(original=original):
                changed = dict(self.expected)
                changed["unexpected.txt"] = changed.pop(original)
                with self.assertRaises(publisher.PublicationError):
                    publisher.publish_release(
                        api, REPOSITORY, SHA, VERSION, "notes", changed,
                        expected_validation=(10, 1), validation_check=self.validation)
        self.assertEqual([], api.calls)

    def test_network_errors_do_not_echo_token_or_response_content(self):
        secret = "synthetic-secret-must-not-appear"
        for error in (URLError("https://invalid/" + secret), HTTPError("https://invalid/" + secret, 403, secret, {}, None)):
            api = publisher.GitHubApi(secret)
            with patch.object(api.opener, "open", side_effect=error), self.assertRaises(publisher.PublicationError) as caught:
                api.request("GET", BASE + "/releases/tags/" + TAG)
            self.assertNotIn(secret, str(caught.exception))

    def test_automatic_publication_checks_both_refs_before_staging_and_after_validation(self):
        self.prepare_automatic_metadata()
        api = self.automatic_api()
        self.publish_automatically(api)
        publication = next(index for index, (method, _, _) in enumerate(api.calls) if method == "PATCH")
        first_mutation = next(index for index, (method, _, _) in enumerate(api.calls) if method != "GET")
        last_upload = max(index for index, (method, path, _) in enumerate(api.calls)
                          if method == "POST" and "/assets?" in path)
        for branch in (MAINTENANCE_BRANCH, CANDIDATE_BRANCH):
            encoded_branch = branch.replace("/", "%2F")
            checks = [index for index, (method, path, _) in enumerate(api.calls)
                      if method == "GET" and path == BASE + "/git/ref/heads/" + encoded_branch]
            self.assertEqual(2, len(checks))
            self.assertLess(checks[0], first_mutation)
            self.assertGreater(checks[1], last_upload)
            self.assertLess(checks[1], publication)
        self.assertTrue(api.calls[publication - 1][1].startswith(BASE + "/git/ref/heads/"))
        self.assertEqual(1, self.validation_calls)
        self.assertFalse(api.release["draft"])
        self.assertEqual("true", api.release["make_latest"])

    def test_automatic_branch_drift_or_missing_ref_prevents_all_mutations(self):
        self.prepare_automatic_metadata()
        for branch in (MAINTENANCE_BRANCH, CANDIDATE_BRANCH):
            for missing in (False, True):
                with self.subTest(branch=branch, missing=missing):
                    api = self.automatic_api()
                    if missing:
                        del api.branches[branch]
                    else:
                        api.branches[branch] = "b" * 40
                    with self.assertRaisesRegex(publisher.PublicationError, "branch no longer points"):
                        self.publish_automatically(api)
                    self.assert_no_mutation(api)

    def test_automatic_ref_drift_during_upload_or_validation_keeps_release_draft(self):
        self.prepare_automatic_metadata()
        for branch in (MAINTENANCE_BRANCH, CANDIDATE_BRANCH):
            for during_validation in (False, True):
                with self.subTest(branch=branch, during_validation=during_validation):
                    api = self.automatic_api()
                    def advance_branch(current=api, changed=branch):
                        current.branches[changed] = "b" * 40
                    if during_validation:
                        def validation():
                            advance_branch()
                            return {"run_id": 10, "attempt": 1}
                        with patch.object(self, "validation", side_effect=validation):
                            with self.assertRaisesRegex(publisher.PublicationError, "branch no longer points"):
                                self.publish_automatically(api)
                    else:
                        api.after_upload = advance_branch
                        with self.assertRaisesRegex(publisher.PublicationError, "branch no longer points"):
                            self.publish_automatically(api)
                    self.assertEqual(4, len(api.assets))
                    self.assertTrue(api.release["draft"])
                    self.assert_not_published(api)

    def test_automatic_version_must_advance_latest_even_with_explicit_override(self):
        self.prepare_automatic_metadata()
        for version in ("0.1.1", "0.1.2", "9.9.9"):
            for make_latest in (None, True):
                with self.subTest(version=version, make_latest=make_latest):
                    api = self.automatic_api(latest={
                        "id": 88, "tag_name": "v" + version + "-previous", "draft": False, "prerelease": False,
                    })
                    with self.assertRaisesRegex(publisher.PublicationError, "strictly newer than Latest"):
                        self.publish_automatically(api, make_latest=make_latest)
                    self.assert_no_mutation(api)

    def test_automatic_prerelease_skips_latest_version_order_but_keeps_version_code_gate(self):
        self.prepare_automatic_metadata()
        latest = {"id": 88, "tag_name": "v9.9.9-future-stable", "draft": False, "prerelease": False}
        api = self.automatic_api(latest=latest)
        self.publish_automatically(api, prerelease=True)
        self.assertTrue(api.release["prerelease"])
        self.assertEqual("false", api.release["make_latest"])
        self.assertEqual(latest, api.latest)

        api = self.automatic_api(latest=latest)
        api.latest_build_info = "VersionCode: 82\n"
        with self.assertRaisesRegex(publisher.PublicationError, "versionCode must be greater"):
            self.publish_automatically(api, prerelease=True)
        self.assert_no_mutation(api)

    def test_automatic_version_code_must_advance_latest_build_info(self):
        self.prepare_automatic_metadata()
        for previous_code in ("82", "83"):
            with self.subTest(previous_code=previous_code):
                api = self.automatic_api()
                api.latest_build_info = "VersionCode: " + previous_code + "\n"
                with self.assertRaisesRegex(publisher.PublicationError, "versionCode must be greater"):
                    self.publish_automatically(api, make_latest=True)
                self.assert_no_mutation(api)

    def test_automatic_latest_evidence_must_exist_and_have_one_valid_version_code(self):
        self.prepare_automatic_metadata()
        for evidence in ("", "VersionCode: 0\n", "VersionCode: releaseCode\n",
                         "VersionCode: 80\nVersionCode: 80\n", "VersionCode: 2100000001\n"):
            with self.subTest(evidence=evidence):
                api = self.automatic_api()
                api.latest_build_info = evidence
                with self.assertRaises(publisher.PublicationError):
                    self.publish_automatically(api)
                self.assert_no_mutation(api)
        for assets in ([], [{"id": 901, "name": "build-info.txt", "state": "new"}],
                       [{"id": 901, "name": "build-info.txt", "state": "uploaded"},
                        {"id": 902, "name": "build-info.txt", "state": "uploaded"}]):
            with self.subTest(assets=assets):
                api = self.automatic_api()
                api.latest_assets = assets
                with self.assertRaises(publisher.PublicationError):
                    self.publish_automatically(api)
                self.assert_no_mutation(api)
        api = self.automatic_api(latest=None)
        with self.assertRaisesRegex(publisher.PublicationError, "existing Latest"):
            self.publish_automatically(api)
        self.assert_no_mutation(api)

    def test_automatic_latest_version_code_is_checked_again_after_upload(self):
        self.prepare_automatic_metadata()
        api = self.automatic_api()
        api.after_upload = lambda peer: setattr(peer, "latest_build_info", "VersionCode: 82\n")
        with self.assertRaisesRegex(publisher.PublicationError, "versionCode must be greater"):
            self.publish_automatically(api)
        self.assertTrue(api.release["draft"])
        self.assert_not_published(api)

    def test_automatic_source_and_build_info_change_after_upload_keeps_release_draft(self):
        self.prepare_automatic_metadata()
        api = self.automatic_api()
        def change_metadata_after_upload(peer):
            if len(peer.assets) == 4:
                gradle = self.root / "app/build.gradle.kts"
                gradle.write_text(gradle.read_text().replace("versionCode = 82", "versionCode = 83"))
                evidence = self.root / "build-info.txt"
                evidence.write_text(evidence.read_text().replace("VersionCode: 82", "VersionCode: 83"))
        api.after_upload = change_metadata_after_upload
        with self.assertRaisesRegex(publisher.PublicationError, "changed after artifact collection"):
            self.publish_automatically(api)
        self.assertTrue(api.release["draft"])
        self.assert_not_published(api)

    def test_main_only_enables_automatic_guard_for_the_true_environment_flag(self):
        self.prepare_automatic_metadata()
        notes = self.root / "notes.md"
        notes.write_text("release notes")
        guard_factory = publisher.automatic_release_guard
        def fixture_guard(*args, **kwargs):
            return guard_factory(*args, **kwargs, root=self.root)
        for mode in (None, "false", "true"):
            with self.subTest(mode=mode):
                api = self.automatic_api()
                api.branches[MAINTENANCE_BRANCH] = "b" * 40
                environment = {
                    "GH_TOKEN": "synthetic-token", "GITHUB_REPOSITORY": REPOSITORY, "GITHUB_SHA": SHA,
                    "VALIDATION_RUN_ID": "10", "VALIDATION_ATTEMPT": "1",
                    "UPSTREAM_BASE_BRANCH": MAINTENANCE_BRANCH, "GITHUB_REF_NAME": CANDIDATE_BRANCH,
                }
                if mode is not None:
                    environment["UPSTREAM_AUTO_RELEASE"] = mode
                with (patch.dict(publisher.os.environ, environment, clear=True),
                      patch.object(publisher.sys, "argv", [
                          "publish-verified-release.py", "--version", AUTOMATIC_VERSION, "--notes-file", str(notes)]),
                      patch.object(publisher, "GitHubApi", return_value=api),
                      patch.object(publisher, "collect_assets", return_value=self.expected),
                      patch.object(publisher, "automatic_release_guard", side_effect=fixture_guard) as factory,
                      patch.object(publisher, "recheck_validation", return_value=(10, 1)),
                      patch.object(publisher.sys, "stdout"), patch.object(publisher.sys, "stderr")):
                    self.assertEqual(1 if mode == "true" else 0, publisher.main())
                self.assertEqual(1 if mode == "true" else 0, factory.call_count)
                if mode == "true":
                    self.assert_no_mutation(api)
                else:
                    self.assertFalse(api.release["draft"])

    def test_main_environment_selects_prerelease_without_promoting_latest(self):
        self.prepare_automatic_metadata()
        notes = self.root / "notes.md"
        notes.write_text("release notes")
        latest = {"id": 88, "tag_name": "v0.1.0-stable", "draft": False, "prerelease": False}
        api = self.automatic_api(latest=latest)
        environment = {
            "GH_TOKEN": "synthetic-token", "GITHUB_REPOSITORY": REPOSITORY, "GITHUB_SHA": SHA,
            "VALIDATION_RUN_ID": "10", "VALIDATION_ATTEMPT": "1", "PRE_RELEASE_RELEASE": "true",
        }
        with (patch.dict(publisher.os.environ, environment, clear=True),
              patch.object(publisher.sys, "argv", [
                  "publish-verified-release.py", "--version", AUTOMATIC_VERSION, "--notes-file", str(notes)]),
              patch.object(publisher, "GitHubApi", return_value=api),
              patch.object(publisher, "collect_assets", return_value=self.expected),
              patch.object(publisher, "recheck_validation", return_value=(10, 1)),
              patch.object(publisher.sys, "stdout"), patch.object(publisher.sys, "stderr")):
            self.assertEqual(0, publisher.main())
        self.assertTrue(api.release["prerelease"])
        self.assertEqual(latest, api.latest)

    def test_invalid_prerelease_environment_fails_before_mutation(self):
        notes = self.root / "notes.md"
        notes.write_text("release notes")
        api = FakeApi(self.expected)
        environment = {
            "GH_TOKEN": "synthetic-token", "GITHUB_REPOSITORY": REPOSITORY, "GITHUB_SHA": SHA,
            "VALIDATION_RUN_ID": "10", "VALIDATION_ATTEMPT": "1", "PRE_RELEASE_RELEASE": "yes",
        }
        with (patch.dict(publisher.os.environ, environment, clear=True),
              patch.object(publisher.sys, "argv", [
                  "publish-verified-release.py", "--version", VERSION, "--notes-file", str(notes)]),
              patch.object(publisher, "GitHubApi", return_value=api),
              patch.object(publisher, "collect_assets", return_value=self.expected),
              patch.object(publisher.sys, "stdout"), patch.object(publisher.sys, "stderr")):
            self.assertEqual(1, publisher.main())
        self.assert_no_mutation(api)

    def test_manual_publication_keeps_its_existing_latest_and_metadata_behavior(self):
        self.prepare_automatic_metadata()
        api = self.automatic_api()
        api.latest_build_info = "VersionCode: 999\n"
        api.branches[MAINTENANCE_BRANCH] = "b" * 40
        publisher.publish_release(
            api, REPOSITORY, SHA, AUTOMATIC_VERSION, "manual notes", self.expected,
            expected_validation=(10, 1), validation_check=self.validation)
        self.assertFalse(api.release["draft"])
        self.assertFalse(any("/git/ref/heads/" in path or "/releases/assets/901" in path
                             for _, path, _ in api.calls))

    def test_automatic_no_make_latest_is_rejected_before_mutation(self):
        self.prepare_automatic_metadata()
        api = self.automatic_api()
        with self.assertRaisesRegex(publisher.PublicationError, "--no-make-latest"):
            self.publish_automatically(api, make_latest=False)
        self.assert_no_mutation(api)

    def test_automatic_existing_public_release_is_idempotent_even_after_newer_latest(self):
        self.prepare_automatic_metadata()
        for latest in (_AUTO_LATEST, {
                "id": 88, "tag_name": "v9.9.9-newer-release", "draft": False, "prerelease": False}):
            with self.subTest(latest=latest):
                api = self.automatic_api(draft=False, existing=self.assets(), latest=latest)
                api.latest_build_info = "VersionCode: 999\n"
                before = copy.deepcopy(api.release)
                self.assertIn("left unchanged", self.publish_automatically(api)[1])
                self.assertEqual(before, api.release)
                self.assert_no_mutation(api)

    def test_automatic_public_prerelease_recovery_preserves_stable_latest(self):
        self.prepare_automatic_metadata()
        latest = {"id": 88, "tag_name": "v9.9.9-stable", "draft": False, "prerelease": False}
        api = self.automatic_api(draft=False, existing=self.assets(), latest=latest, prerelease=True)
        before = copy.deepcopy(api.release)
        self.assertIn("left unchanged", self.publish_automatically(api, prerelease=True)[1])
        self.assertEqual(before, api.release)
        self.assertEqual(latest, api.latest)
        self.assert_no_mutation(api)

    def test_automatic_build_info_must_match_all_source_metadata(self):
        self.prepare_automatic_metadata()
        evidence = self.root / "build-info.txt"
        original = evidence.read_text()
        replacements = (
            ("VersionName: " + AUTOMATIC_VERSION, "VersionName: 0.1.0-upstream-v0.1.6062"),
            ("VersionCode: 82", "VersionCode: 81"),
            ("CoreVersion: 0.1.6062-androidhost.4", "CoreVersion: 0.1.6061-androidhost.4"),
            ("UpstreamTag: v0.1.6062", "UpstreamTag: v0.1.6061"),
            ("UpstreamRevision: " + "c" * 40, "UpstreamRevision: " + "d" * 40),
            ("Commit: " + SHA, "Commit: " + "b" * 40),
            ("Source: yetone/magpie", "Source: another/magpie"),
        )
        for before, after in replacements:
            with self.subTest(field=before.split(":")[0]):
                evidence.write_text(original.replace(before, after))
                api = self.automatic_api()
                with self.assertRaisesRegex(publisher.PublicationError, "build-info differs"):
                    self.publish_automatically(api)
                self.assert_no_mutation(api)
        evidence.write_text(original + "VersionCode: 82\n")
        api = self.automatic_api()
        with self.assertRaisesRegex(publisher.PublicationError, "duplicate"):
            self.publish_automatically(api)
        self.assert_no_mutation(api)

    def test_automatic_gradle_literals_and_locked_upstream_suffix_are_required(self):
        self.prepare_automatic_metadata()
        gradle = self.root / "app/build.gradle.kts"
        original = gradle.read_text()
        for changed in (original.replace("versionCode = 82", "versionCode = releaseCode"),
                        original + "versionCode = 83\n", original + 'versionName = "0.1.2"\n'):
            with self.subTest(gradle=changed):
                gradle.write_text(changed)
                api = self.automatic_api()
                with self.assertRaisesRegex(publisher.PublicationError, "one literal Android"):
                    self.publish_automatically(api)
                self.assert_no_mutation(api)
        gradle.write_text(original)
        lock = self.root / "upstream.lock.properties"
        lock.write_text(lock.read_text().replace("6062", "6063"))
        api = self.automatic_api()
        with self.assertRaisesRegex(publisher.PublicationError, "end with the locked upstream tag"):
            self.publish_automatically(api)
        self.assert_no_mutation(api)

    def test_asset_raw_download_follows_trusted_redirect_without_authorization(self):
        api = publisher.GitHubApi("synthetic-secret")
        redirect = HTTPError("https://api.github.com" + BASE + "/releases/assets/901", 302,
                             "Found", {"Location": "https://release-assets.githubusercontent.com/evidence"}, None)
        with patch.object(api.opener, "open", side_effect=[redirect, BytesIO(b"VersionCode: 80\n")]) as download:
            self.assertEqual("VersionCode: 80\n", api.asset_text(BASE + "/releases/assets/901"))
        requests = [call.args[0] for call in download.call_args_list]
        self.assertEqual("Bearer synthetic-secret", requests[0].get_header("Authorization"))
        self.assertIsNone(requests[1].get_header("Authorization"))

    def test_asset_raw_download_rejects_untrusted_redirects_and_oversized_evidence(self):
        for location in ("https://example.com/evidence", "http://release-assets.githubusercontent.com/evidence",
                         "https://user@release-assets.githubusercontent.com/evidence"):
            with self.subTest(location=location):
                api = publisher.GitHubApi("synthetic-secret")
                redirect = HTTPError("https://api.github.com" + BASE + "/releases/assets/901", 302,
                                     "Found", {"Location": location}, None)
                with patch.object(api.opener, "open", side_effect=redirect) as download:
                    with self.assertRaises(publisher.PublicationError):
                        api.asset_text(BASE + "/releases/assets/901")
                self.assertEqual(1, download.call_count)
        api = publisher.GitHubApi("synthetic-secret")
        with patch.object(api.opener, "open", return_value=BytesIO(b"x" * (64 * 1024 + 1))):
            with self.assertRaisesRegex(publisher.PublicationError, "size limit"):
                api.asset_text(BASE + "/releases/assets/901")


if __name__ == "__main__":
    unittest.main()

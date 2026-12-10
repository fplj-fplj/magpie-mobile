#!/usr/bin/env python3
"""Offline fixtures for Android upstream-release metadata preparation."""
import contextlib
import importlib.util
import io
from pathlib import Path
import sys
import tempfile
import unittest
from unittest import mock

SCRIPT = Path(__file__).with_name("prepare-upstream-release.py")
spec = importlib.util.spec_from_file_location("prepare_upstream_release", SCRIPT)
prepare = importlib.util.module_from_spec(spec)
sys.modules[spec.name] = prepare
spec.loader.exec_module(prepare)


class PrepareUpstreamReleaseTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.gradle = self.root / "app/build.gradle.kts"
        self.gradle.parent.mkdir()
        self.notes = self.root / "RELEASE_NOTES.md"
        self.lock = self.root / "upstream.lock.properties"
        self.previous_tag = "v0.1.6061"
        self.previous_revision = "a" * 40
        self.target_tag = "v0.1.6062"
        self.target_revision = "b" * 40
        self.write_gradle()
        self.write_lock()
        self.notes.write_text("## Earlier release\n\n- Keep this history.\n", encoding="utf-8")

    def write_gradle(self, version_code=81, version_name="0.1.80-upstream-v0.1.6061"):
        self.gradle.write_text(
            'plugins { id("com.android.application") }\n'
            "android {\n    defaultConfig {\n"
            '        applicationId = "cc.fplj.magpiemobile"\n'
            f"        versionCode = {version_code}\n"
            f'        versionName = "{version_name}"\n'
            "    }\n}\n",
            encoding="utf-8",
        )

    def write_lock(self, tag=None, revision=None):
        tag = tag or self.target_tag
        revision = revision or self.target_revision
        version = tag.removeprefix("v")
        self.lock.write_text(
            "\n".join((
                "schemaVersion=1",
                "repository=yetone/magpie",
                "tag=" + tag,
                "revision=" + revision,
                "version=" + version,
                "goVersion=1.26.8",
                "coreVersion=" + version + "-androidhost.4",
                "coreSuffix=-androidhost.4",
                "",
            )),
            encoding="utf-8",
        )

    def prepare_release(self, **kwargs):
        return prepare.prepare_release(**{
            "root": self.root,
            "previous_tag": self.previous_tag,
            "previous_revision": self.previous_revision,
            **kwargs,
        })

    def snapshot(self):
        return self.gradle.read_bytes(), self.notes.read_bytes(), self.lock.read_bytes()

    def test_bumps_mobile_version_and_records_exact_transition_without_changing_lock(self):
        old_gradle, old_notes, old_lock = self.snapshot()
        result = self.prepare_release()
        self.assertEqual(82, result["versionCode"])
        self.assertEqual("0.1.81-upstream-v0.1.6062", result["versionName"])
        expected_gradle = old_gradle.replace(b"versionCode = 81", b"versionCode = 82").replace(
            b"0.1.80-upstream-v0.1.6061", b"0.1.81-upstream-v0.1.6062",
        )
        self.assertEqual(expected_gradle, self.gradle.read_bytes())
        notes = self.notes.read_text(encoding="utf-8")
        self.assertTrue(notes.startswith("## Magpie-Mobile 0.1.81-upstream-v0.1.6062"))
        self.assertIn(f"`{self.previous_tag}` → `{self.target_tag}`", notes)
        self.assertIn(f"`{self.previous_revision}` → `{self.target_revision}`", notes)
        for required in ("Validation attempt", "regression", "runtime-emulator", "SHA-256", "固定签名"):
            self.assertIn(required, notes)
        self.assertTrue(self.notes.read_bytes().endswith(old_notes))
        self.assertEqual(old_lock, self.lock.read_bytes())

    def test_repeated_preparation_does_not_increment_or_duplicate_notes(self):
        first = self.prepare_release()
        prepared_files = self.snapshot()
        second = self.prepare_release()
        self.assertTrue(first["versionUpdated"])
        self.assertFalse(second["versionUpdated"])
        self.assertFalse(second["changed"])
        self.assertEqual("already_prepared", second["status"])
        self.assertEqual(prepared_files, self.snapshot())

    def test_existing_target_suffix_keeps_version_and_can_recover_missing_notes(self):
        self.write_gradle(version_code=82, version_name="0.1.81-upstream-v0.1.6062")
        gradle_before = self.gradle.read_bytes()
        self.notes.unlink()
        result = self.prepare_release()
        self.assertFalse(result["versionUpdated"])
        self.assertEqual(82, result["versionCode"])
        self.assertEqual(gradle_before, self.gradle.read_bytes())
        self.assertIn(f"`{self.previous_tag}` → `{self.target_tag}`", self.notes.read_text(encoding="utf-8"))
        self.assertFalse(self.prepare_release()["changed"])

    def test_plain_mobile_version_and_nondefault_major_minor_are_supported(self):
        self.write_gradle(version_code=123, version_name="2.7.9")
        result = self.prepare_release()
        self.assertEqual(124, result["versionCode"])
        self.assertEqual("2.7.10-upstream-v0.1.6062", result["versionName"])

    def test_upper_android_version_code_is_allowed_once_and_retry_is_safe(self):
        self.write_gradle(version_code=2_099_999_999)
        self.assertEqual(2_100_000_000, self.prepare_release()["versionCode"])
        self.assertFalse(self.prepare_release()["changed"])

    def test_exhausted_or_invalid_android_version_code_leaves_files_unchanged(self):
        for version_code in (0, 2_100_000_000, 2_100_000_001):
            with self.subTest(version_code=version_code):
                self.write_gradle(version_code=version_code)
                before = self.snapshot()
                with self.assertRaises(prepare.PreparationError):
                    self.prepare_release()
                self.assertEqual(before, self.snapshot())

    def test_unchanged_lock_is_noop_only_when_android_version_matches(self):
        self.write_lock(tag=self.previous_tag, revision=self.previous_revision)
        before = self.snapshot()
        self.assertFalse(self.prepare_release()["changed"])
        self.assertEqual(before, self.snapshot())
        self.write_gradle(version_name="0.1.80-upstream-v0.1.6060")
        before = self.snapshot()
        with self.assertRaises(prepare.PreparationError):
            self.prepare_release()
        self.assertEqual(before, self.snapshot())

    def test_unchanged_tag_cannot_hide_moved_upstream_revision(self):
        self.write_lock(tag=self.previous_tag)
        before = self.snapshot()
        with self.assertRaisesRegex(prepare.PreparationError, "different revision"):
            self.prepare_release()
        self.assertEqual(before, self.snapshot())

    def test_unchanged_lock_does_not_create_missing_release_notes(self):
        self.write_lock(tag=self.previous_tag, revision=self.previous_revision)
        self.notes.unlink()
        gradle_before = self.gradle.read_bytes()
        self.assertFalse(self.prepare_release()["changed"])
        self.assertFalse(self.notes.exists())
        self.assertEqual(gradle_before, self.gradle.read_bytes())

    def test_downgrade_and_unrelated_version_suffix_are_rejected_before_writing(self):
        self.write_lock(tag="v0.1.6060")
        before = self.snapshot()
        with self.assertRaisesRegex(prepare.PreparationError, "downgrade"):
            self.prepare_release()
        self.assertEqual(before, self.snapshot())
        self.write_lock()
        self.write_gradle(version_name="0.1.80-upstream-v0.1.6000")
        before = self.snapshot()
        with self.assertRaisesRegex(prepare.PreparationError, "suffix disagrees"):
            self.prepare_release()
        self.assertEqual(before, self.snapshot())

    def test_malformed_or_duplicate_gradle_versions_are_rejected(self):
        original = self.gradle.read_text(encoding="utf-8")
        cases = (
            original.replace("versionCode = 81", "versionCode = releaseCode"),
            original + "versionCode = 99\n",
            original.replace('versionName = "0.1.80-upstream-v0.1.6061"', "versionName = project.version"),
            original + 'versionName = "0.1.81"\n',
            original.replace("0.1.80-upstream-v0.1.6061", "0.1-upstream-v0.1.6061"),
            original.replace("0.1.80-upstream-v0.1.6061", "0.1.80-upstream-unknown"),
        )
        for gradle in cases:
            with self.subTest(gradle=gradle):
                self.gradle.write_text(gradle, encoding="utf-8")
                before = self.snapshot()
                with self.assertRaises(prepare.PreparationError):
                    self.prepare_release()
                self.assertEqual(before, self.snapshot())

    def test_invalid_previous_identity_and_lock_leave_metadata_unchanged(self):
        before = self.snapshot()
        for values in ({"previous_tag": "v0.1.6061-rc1"}, {"previous_revision": "short"}):
            with self.subTest(values=values):
                with self.assertRaises(prepare.PreparationError):
                    self.prepare_release(**values)
                self.assertEqual(before, self.snapshot())
        self.lock.write_text(self.lock.read_text(encoding="utf-8") + "revision=" + "c" * 40 + "\n", encoding="utf-8")
        before = self.snapshot()
        with self.assertRaisesRegex(prepare.PreparationError, "invalid upstream lock"):
            self.prepare_release()
        self.assertEqual(before, self.snapshot())

    def test_mismatched_existing_auto_notes_are_not_overwritten_or_duplicated(self):
        self.prepare_release()
        self.notes.write_text(
            self.notes.read_text(encoding="utf-8").replace(self.target_revision, "c" * 40),
            encoding="utf-8",
        )
        before = self.snapshot()
        with self.assertRaisesRegex(prepare.PreparationError, "release notes disagree"):
            self.prepare_release()
        self.assertEqual(before, self.snapshot())

    def test_second_file_write_failure_restores_original_gradle_and_notes(self):
        before = self.snapshot()
        original_write = prepare.atomic_write
        failed = False

        def fail_notes_once(path, data):
            nonlocal failed
            if path == self.notes and not failed:
                failed = True
                raise OSError("fixture write failure")
            original_write(path, data)

        with mock.patch.object(prepare, "atomic_write", side_effect=fail_notes_once):
            with self.assertRaisesRegex(prepare.PreparationError, "restored"):
                self.prepare_release()
        self.assertEqual(before, self.snapshot())

    def test_cli_uses_explicit_root_and_returns_safe_github_outputs(self):
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            code = prepare.main([
                "--root", str(self.root),
                "--previous-tag", self.previous_tag,
                "--previous-revision", self.previous_revision,
                "--format", "github-output",
            ])
        self.assertEqual(0, code)
        self.assertEqual(
            "version_code=82\nversion_name=0.1.81-upstream-v0.1.6062\nchanged=true\n",
            output.getvalue(),
        )


if __name__ == "__main__":
    unittest.main()

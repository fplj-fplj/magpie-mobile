#!/usr/bin/env python3
"""Offline tests for lock parsing, stable-release detection and three-way sync."""
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

SCRIPT = Path(__file__).with_name("sync-upstream.py")
spec = importlib.util.spec_from_file_location("sync_upstream", SCRIPT)
sync = importlib.util.module_from_spec(spec)
sys.modules[spec.name] = sync
spec.loader.exec_module(sync)


class FakeApi:
    def __init__(self, responses):
        self.responses = responses

    def get(self, path):
        value = self.responses[path]
        if isinstance(value, Exception):
            raise value
        return value


class UpstreamSyncTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.repo = self.root / "source"
        self.patch_root = self.root / "patch"
        self.lock_path = self.root / "upstream.lock.properties"
        self.report = self.root / "evidence" / "report.json"
        self.patch_root.mkdir()
        self.repo.mkdir()
        self.environment = {
            **os.environ,
            "GIT_AUTHOR_NAME": "Fixture",
            "GIT_AUTHOR_EMAIL": "fixture@example.invalid",
            "GIT_COMMITTER_NAME": "Fixture",
            "GIT_COMMITTER_EMAIL": "fixture@example.invalid",
        }

    def command(self, *args, check=True):
        return subprocess.run(
            args,
            cwd=self.repo,
            env=self.environment,
            check=check,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
        )

    def git(self, *args, check=True):
        return self.command("git", *args, check=check)

    def commit(self, message):
        self.git("add", "-A")
        self.git("commit", "-m", message)
        return self.git("rev-parse", "HEAD").stdout.strip()

    def make_fixture(self, conflict=False, overlay_collision=False):
        self.git("init")
        self.git("config", "user.name", "Fixture")
        self.git("config", "user.email", "fixture@example.invalid")
        (self.repo / "go.mod").write_text(
            "module github.com/yetone/magpie\n\ngo 1.26.8\n",
            encoding="utf-8",
        )
        source_dir = self.repo / "internal"
        source_dir.mkdir()
        padding = "".join(f"const Padding{index} = {index}\n" for index in range(12))
        base = f'package sample\n\nconst Value = "old"\n{padding}const Keep = true\n'.encode()
        (source_dir / "sample.go").write_bytes(base)
        base_revision = self.commit("base")

        overlay = self.patch_root / "overlay/internal/mobilepolicy"
        overlay.mkdir(parents=True)
        overlay_data = b"package mobilepolicy\nconst Enabled = true\n"
        (overlay / "enabled.go").write_bytes(overlay_data)

        manifest = {
            "schemaVersion": 1,
            "sourceRevision": base_revision,
            "goVersion": "1.26.8",
            "checks": [{
                "path": "go.mod",
                "sha256": hashlib.sha256((self.repo / "go.mod").read_bytes()).hexdigest(),
            }],
            "patches": [{
                "path": "internal/sample.go",
                "sha256": hashlib.sha256(base).hexdigest(),
                "resultSha256": hashlib.sha256(
                    base.replace(b'"old"', b'"android"')
                ).hexdigest(),
                "replacements": [{"old": '"old"', "new": '"android"'}],
            }],
            "overlays": [{
                "path": "internal/mobilepolicy/enabled.go",
                "sha256": hashlib.sha256(overlay_data).hexdigest(),
            }],
        }
        (self.patch_root / "manifest.json").write_text(
            json.dumps(manifest, indent=2) + "\n",
            encoding="utf-8",
        )
        self.lock_path.write_text(
            "\n".join((
                "schemaVersion=1",
                "repository=yetone/magpie",
                "tag=v0.1.3781",
                "revision=" + base_revision,
                "version=0.1.3781",
                "goVersion=1.26.8",
                "coreVersion=0.1.3781-androidhost.4",
                "coreSuffix=-androidhost.4",
                "",
            )),
            encoding="utf-8",
        )

        if conflict:
            target = base.replace(b'"old"', b'"upstream"')
        else:
            target = base.replace(b"Keep = true", b"Keep = false")
        (self.repo / "internal/sample.go").write_bytes(target)
        if overlay_collision:
            collision = self.repo / "internal/mobilepolicy/enabled.go"
            collision.parent.mkdir()
            collision.write_text("upstream-owned\n", encoding="utf-8")
        target_revision = self.commit("target")
        self.git("tag", "v0.1.4759")
        return base_revision, target_revision, target

    def adapt(self, target_revision):
        return sync.adapt_upstream(
            lock_path=self.lock_path,
            patch_root=self.patch_root,
            upstream_root=self.repo,
            target_tag="v0.1.4759",
            target_revision=target_revision,
            report_path=self.report,
            enforce_android_security=False,
        )

    def test_detect_accepts_only_stable_release_and_compares_revision(self):
        lock = sync.LOCK_READER.load_lock(self._write_minimal_lock())
        api = FakeApi({
            "/repos/yetone/magpie/releases/latest": {
                "tag_name": "v0.1.4759",
                "draft": False,
                "prerelease": False,
                "html_url": "https://example.invalid/release",
            },
        })
        with mock.patch.object(sync, "resolve_tag_commit", return_value="b" * 40):
            result = sync.detect_release(api, lock)
        self.assertTrue(result["updateAvailable"])
        self.assertEqual("v0.1.4759", result["tag"])
        self.assertEqual("0.1.4759", result["version"])
        self.assertEqual("0.1.4759-androidhost.4", result["coreVersion"])

        api.responses["/repos/yetone/magpie/releases/latest"]["tag_name"] = "v0.1.3781"
        with mock.patch.object(sync, "resolve_tag_commit", return_value="a" * 40):
            current = sync.detect_release(api, lock)
        self.assertFalse(current["updateAvailable"])

        api.responses["/repos/yetone/magpie/releases/latest"]["prerelease"] = True
        with self.assertRaisesRegex(sync.SyncError, "non-prerelease"):
            sync.detect_release(api, lock)

    def test_annotated_release_tag_is_peeled_to_commit(self):
        tag_object = "b" * 40
        commit = "c" * 40
        api = FakeApi({
            "/repos/yetone/magpie/git/ref/tags/v0.1.4759": {
                "ref": "refs/tags/v0.1.4759",
                "object": {"type": "tag", "sha": tag_object},
            },
            f"/repos/yetone/magpie/git/tags/{tag_object}": {
                "sha": tag_object,
                "object": {"type": "commit", "sha": commit},
            },
        })
        self.assertEqual(commit, sync.resolve_tag_commit(api, "yetone/magpie", "v0.1.4759"))

    def _write_minimal_lock(self):
        self.lock_path.write_text(
            "\n".join((
                "schemaVersion=1",
                "repository=yetone/magpie",
                "tag=v0.1.3781",
                "revision=" + "a" * 40,
                "version=0.1.3781",
                "goVersion=1.26.8",
                "coreVersion=0.1.3781-androidhost.4",
                "coreSuffix=-androidhost.4",
                "",
            )),
            encoding="utf-8",
        )
        return self.lock_path

    def test_three_way_success_regenerates_whole_file_patch_and_lock(self):
        _, target_revision, target = self.make_fixture()
        code, report = self.adapt(target_revision)
        self.assertEqual(0, code)
        self.assertEqual("adapted", report["status"])

        manifest = json.loads((self.patch_root / "manifest.json").read_text(encoding="utf-8"))
        lock = sync.LOCK_READER.load_lock(self.lock_path)
        self.assertEqual(target_revision, manifest["sourceRevision"])
        self.assertEqual(target_revision, lock["revision"])
        self.assertEqual("v0.1.4759", lock["tag"])
        self.assertEqual("0.1.4759-androidhost.4", lock["coreVersion"])
        self.assertEqual(1, len(manifest["patches"]))
        self.assertEqual(1, len(manifest["patches"][0]["replacements"]))
        replacement = manifest["patches"][0]["replacements"][0]
        self.assertEqual(target.decode(), replacement["old"])
        self.assertIn('const Keep = false', replacement["new"])
        self.assertIn('const Value = "android"', replacement["new"])
        self.assertTrue((self.report.parent / "adaptation.patch").is_file())

    def test_conflict_retains_lock_and_reports_markers(self):
        _, target_revision, _ = self.make_fixture(conflict=True)
        lock_before = self.lock_path.read_bytes()
        manifest_before = (self.patch_root / "manifest.json").read_bytes()
        code, report = self.adapt(target_revision)
        self.assertEqual(2, code)
        self.assertEqual("conflict", report["status"])
        self.assertIn("internal/sample.go", report["conflictFiles"])
        self.assertIn("internal/sample.go", report["conflictMarkers"])
        self.assertEqual(lock_before, self.lock_path.read_bytes())
        self.assertEqual(manifest_before, (self.patch_root / "manifest.json").read_bytes())
        self.assertTrue(self.report.with_suffix(".md").is_file())

    def test_known_import_and_updater_conflicts_are_resolved_narrowly(self):
        (self.repo / "internal").mkdir(parents=True)
        imported = self.repo / "internal/imports.go"
        imported.write_text(
            "package sample\n\nimport (\n"
            "<<<<<<< ours\n"
            '\t"github.com/yetone/magpie/internal/library"\n'
            "=======\n"
            '\t"github.com/yetone/magpie/internal/mobilepolicy"\n'
            ">>>>>>> theirs\n"
            ")\n",
            encoding="utf-8",
        )
        self.assertEqual(
            "internal/imports.go",
            sync.auto_resolve_conflict_file(self.repo, "internal/imports.go"),
        )
        merged_imports = imported.read_text(encoding="utf-8")
        self.assertNotIn("<<<<<<<", merged_imports)
        self.assertLess(
            merged_imports.index('internal/library"'),
            merged_imports.index('internal/mobilepolicy"'),
        )

        updater = self.repo / "internal/gui/update.go"
        updater.parent.mkdir(parents=True)
        updater.write_text(
            "package gui\n\nfunc (u *updater) start() {\n"
            "<<<<<<< ours\n"
            "\tu.behind = update.ReadBehind(Version)\n"
            "=======\n"
            "\tif mobilepolicy.Enabled {\n"
            "\t\treturn // APK owns native updates; do not place, spawn or register restarter\n"
            "\t}\n"
            ">>>>>>> theirs\n"
            "}\n",
            encoding="utf-8",
        )
        self.assertEqual(
            "internal/gui/update.go",
            sync.auto_resolve_conflict_file(self.repo, "internal/gui/update.go"),
        )
        merged_updater = updater.read_text(encoding="utf-8")
        self.assertLess(merged_updater.index("if mobilepolicy.Enabled"), merged_updater.index("u.behind"))

    def test_android_gateway_mode_keeps_host_policy_and_container_mode(self):
        gatewaymode = self.repo / "internal/gui/gatewaymode.go"
        gatewaymode.parent.mkdir(parents=True, exist_ok=True)
        gatewaymode.write_text(
            "package gui\nfunc gatewayMode(web bool) (bool, string) {\n"
            "\tif !web { return false, \"\" }\n"
            "\tswitch m := settings.Shared().GatewayMode; m { case \"on\", \"off\": return m == \"on\", m }\n"
            "\tif WebGateway.Load() { return true, \"flag\" }\n"
            "<<<<<<< ours\n"
            '\tif mobilepolicy.FullAdmin {\n\t\treturn false, "android-host"\n\t}\n'
            "=======\n"
            '\tif containerKept() {\n\t\treturn true, "container"\n\t}\n'
            ">>>>>>> theirs\n"
            "\t}\n"  # A stale close from outside the upstream conflict hunk.
            "\tif !agentsHere() { return true, \"no-agents\" }\n"
            "\treturn false, \"\"\n"
            "}\nfunc ownSessionsOff() bool {\n"
            "\ton := false\n\tif webPage.Load() {\n\t\tswitch settings.Shared().GatewayMode {\n"
            "\t\tcase \"on\": on = true\n\t\tcase \"off\":\n\t\tdefault:\n"
            "<<<<<<< ours\n"
            "\t\ton = WebGateway.Load() || (!mobilepolicy.FullAdmin && !agentsHereKept())\n"
            "=======\n"
            "\t\ton = WebGateway.Load() || containerKept() || !agentsHereKept()\n"
            ">>>>>>> theirs\n"
            "\t\t}\n\t}\n\townTurned(on)\n\treturn on\n}\n",
            encoding="utf-8",
        )
        self.assertEqual(
            "internal/gui/gatewaymode.go",
            sync.auto_resolve_conflict_file(self.repo, "internal/gui/gatewaymode.go"),
        )
        merged = gatewaymode.read_text(encoding="utf-8")
        self.assertNotIn("<<<<<<<", merged)
        self.assertNotIn("=======", merged)
        self.assertNotIn(">>>>>>>", merged)
        self.assertIn('return false, "android-host"', merged)
        self.assertIn('return true, "container"', merged)
        self.assertIn(
            "(!mobilepolicy.FullAdmin && (containerKept() || !agentsHereKept()))",
            merged,
        )
        self.assertRegex(
            merged,
            r'if containerKept\(\) \{\s+return true, "container"\s+\}\s+'
            r'if !agentsHere\(\) \{\s+return true, "no-agents"\s+\}',
        )

    def test_android_gateway_content_and_sessions_share_full_admin_policy(self):
        gatewaymode = self.repo / "internal/gui/gatewaymode.go"
        gatewaymode.parent.mkdir(parents=True, exist_ok=True)
        gatewaymode.write_text(
            "package gui\n"
            "func gatewayMode(web bool) (bool, string) {\n"
            '\treturn false, "android-host"\n'
            "}\n"
            "func stateGatewayMode(web bool, found int) (*bool, string) {\n"
            "\tif mobilepolicy.FullAdmin { on, why := gatewayMode(true); return &on, why }\n"
            "\treturn nil, \"\"\n"
            "}\n"
            "func ownSessionsOff() bool {\n"
            "<<<<<<< ours\n"
            "\ton := gatewayModeKept()\n"
            "=======\n"
            "\ton := false\n"
            "\tif webPage.Load() {\n"
            "\t\tswitch settings.Shared().GatewayMode {\n"
            "\t\tcase \"on\":\n\t\t\ton = true\n"
            "\t\tcase \"off\":\n"
            "\t\tdefault:\n"
            "\t\t\ton = WebGateway.Load() || (!mobilepolicy.FullAdmin && !agentsHereKept())\n"
            "\t\t}\n\t}\n"
            ">>>>>>> theirs\n"
            "\townTurned(on)\n\treturn on\n}\n"
            "func gatewayModeKept() bool {\n"
            "\tif !webPage.Load() { return false }\n"
            "\ton, _ := gatewaymode.Decide(WebGateway.Load(), containerKept, agentsHereKept)\n"
            "\treturn on\n}\n",
            encoding="utf-8",
        )
        self.assertEqual(
            "internal/gui/gatewaymode.go",
            sync.auto_resolve_conflict_file(self.repo, "internal/gui/gatewaymode.go"),
        )
        merged = gatewaymode.read_text(encoding="utf-8")
        kept_start = merged.index("func gatewayModeKept() bool {")
        kept_end = merged.index("\n}", kept_start) + 2
        kept = merged[kept_start:kept_end]
        own_start = merged.index("func ownSessionsOff() bool {")
        own_end = merged.index("\n}", own_start) + 2
        own_sessions = merged[own_start:own_end]
        state_start = merged.index("func stateGatewayMode(")
        state_end = merged.index("\n}", state_start) + 2
        state = merged[state_start:state_end]
        self.assertIn("switch m := settings.Shared().GatewayMode; m", kept)
        self.assertIn("if WebGateway.Load()", kept)
        self.assertIn("if mobilepolicy.FullAdmin", kept)
        self.assertIn("gatewaymode.Decide(false, containerKept, agentsHereKept)", kept)
        self.assertIn("on := gatewayModeKept()", own_sessions)
        self.assertIn("if mobilepolicy.FullAdmin", state)
        self.assertIn("gatewayMode(true)", state)

    def test_android_lan_guard_preserves_key_proofs_and_requires_mobile_identity(self):
        lan = self.repo / "internal/gateway/lan.go"
        lan.parent.mkdir(parents=True, exist_ok=True)
        lan.write_text(
            "package gateway\nfunc lanGuard() {\n"
            "\tr = takeLocalPathKey(r)\n\twslKeyed := wslKeyHere(r)\n"
            "<<<<<<< ours\n"
            "\tif remote && keyless(r) {\n"
            "\t\tnext.ServeHTTP(w, r)\n\t\treturn\n\t}\n"
            "\tif !remote && !wslKeyed && KeyHere() {\n"
            "\t\tif r2, ok := localKeyed(r); ok { next.ServeHTTP(w, r2); return }\n"
            "\t\tif keylessHere(r) { next.ServeHTTP(w, r); return }\n"
            "\t}\n"
            "=======\n"
            "\tif !mobilepolicy.Enabled && remote && corsPreflight(r) {\n"
            "\t\tnext.ServeHTTP(w, r)\n\t\treturn\n\t}\n"
            "\tif remote && (joinPageOpen(r) || joinAsked(r)) {\n"
            "\t\tnext.ServeHTTP(w, r)\n\t\treturn\n\t}\n"
            "\tif remote && artifactPageAsked(r) {\n"
            "\t\tnext.ServeHTTP(w, r)\n\t\treturn\n\t}\n"
            "\tif !mobilepolicy.Enabled && remote && proveAsked(r) {\n"
            "\t\tnext.ServeHTTP(w, r)\n\t\treturn\n\t}\n"
            ">>>>>>> theirs\n"
            "\tif mobilepolicy.Enabled || remote || managedKey(r) { identifyCaller(w, r) }\n"
            "}\nfunc callerGuard() {\n"
            "<<<<<<< ours\n"
            "\tif access.Caller(r.Context()).KeyID == \"\" && managedKey(r) && (local(r) || keyedFrom(r)) {\n"
            "=======\n"
            "\tif mobilepolicy.Enabled {\n"
            "\t\tif done, _ := r.Context().Value(mobileAuthenticated{}).(bool); !done { identifyCaller(w, r) }\n"
            "\t}\n"
            "\tif access.Caller(r.Context()).KeyID == \"\" && managedKey(r) && (local(r) || remoteKeyed()) {\n"
            ">>>>>>> theirs\n"
            "}\n",
            encoding="utf-8",
        )
        self.assertEqual(
            "internal/gateway/lan.go",
            sync.auto_resolve_conflict_file(self.repo, "internal/gateway/lan.go"),
        )
        merged = lan.read_text(encoding="utf-8")
        self.assertNotIn("<<<<<<<", merged)
        self.assertNotIn("=======", merged)
        self.assertNotIn(">>>>>>>", merged)
        self.assertIn(
            "if remote && keyless(r) && (!mobilepolicy.Enabled || joinPageOpen(r) || joinAsked(r) || artifactPageAsked(r)) {",
            merged,
        )
        self.assertIn("if !mobilepolicy.Enabled && !remote && !wslKeyed && KeyHere() {", merged)
        self.assertIn("if r2, ok := localKeyed(r); ok {", merged)
        self.assertIn("if keylessHere(r) {", merged)
        self.assertIn("takeLocalPathKey(r)", merged)
        self.assertIn("wslKeyHere(r)", merged)
        self.assertIn("mobileAuthenticated{}", merged)
        self.assertIn("local(r) || keyedFrom(r)", merged)
        self.assertNotIn("local(r) || remoteKeyed()", merged)

    def test_android_gateway_state_preserves_upstream_reason_and_full_admin(self):
        desktop = (
            "on, why := gatewaymode.Decide(WebGateway.Load(), containerKept, "
            "func() bool { return found > 0 || agentsHere() })\n"
            "if !on {\n\twhy = \"\"\n}\nreturn &on, why"
        )
        android = (
            "if mobilepolicy.FullAdmin {\n\ton, _ := gatewayMode(true)\n\treturn &on\n}\n"
            "on, _ := gatewaymode.Decide(WebGateway.Load(), containerKept, "
            "func() bool { return found > 0 || agentsHere() })\nreturn &on"
        )
        for ours, theirs in ((desktop, android), (android, desktop)):
            with self.subTest(ours=ours[:20]):
                merged = sync.merge_android_gateway_mode(ours, theirs)
                self.assertIn("if mobilepolicy.FullAdmin", merged)
                self.assertIn("on, why := gatewaymode.Decide", merged)
                self.assertIn("return &on, why", merged)
                self.assertNotIn("return &on\n", merged)
        self.assertIsNone(sync.merge_android_gateway_mode(android.replace("FullAdmin", "Unknown"), desktop))

    def test_android_gateway_normalization_preserves_unknown_conflicts(self):
        gatewaymode = self.repo / "internal/gui/gatewaymode.go"
        gatewaymode.parent.mkdir(parents=True, exist_ok=True)
        known_gateway = (
            "func gatewayMode(web bool) (bool, string) {\n"
            '\treturn false, "android-host"\n'
            "}\n"
        )
        known_sessions = "func ownSessionsOff() bool {\n\treturn false\n}\n"
        unknown_conflict = (
            "<<<<<<< ours\n"
            "\treturn unknownUpstreamPolicy()\n"
            "=======\n"
            "\treturn unknownAndroidPolicy()\n"
            ">>>>>>> theirs\n"
        )
        for function in ("gatewayMode", "ownSessionsOff"):
            with self.subTest(function=function):
                source = (
                    "package gui\n"
                    + (
                        "func gatewayMode(web bool) (bool, string) {\n"
                        + unknown_conflict + "}\n"
                        if function == "gatewayMode" else known_gateway
                    )
                    + (
                        "func ownSessionsOff() bool {\n"
                        + unknown_conflict + "}\n"
                        if function == "ownSessionsOff" else known_sessions
                    )
                )
                gatewaymode.write_text(source, encoding="utf-8")
                self.assertIsNone(sync.auto_resolve_conflict_file(self.repo, "internal/gui/gatewaymode.go"))
                self.assertEqual(source, gatewaymode.read_text(encoding="utf-8"))

    def test_android_plugin_restart_keeps_backoff_and_refreshes_credentials_first(self):
        host = self.repo / "internal/plugin/host.go"
        host.parent.mkdir(parents=True)
        mobile = (
            "\tif androidHostBridgeNeedsRefresh() {\n"
            "\t\thostStale.Store(true)\n"
            "\t}\n"
            "\tif hostStale.Swap(false) && current != nil {\n"
            "\t\tgo current.retire()\n"
            "\t\tcurrent = nil\n"
        )
        upstream = (
            "\tif current == nil {\n"
            "\t\thostStale.Store(false)\n"
            "\t} else if hostStale.Load() {\n"
            "\t\tif wait := staleWait(current); wait > 0 {\n"
            "\t\t\t// the plugins keep changing: this host goes on until it has\n"
            "\t\t\t// lived its wait (staleWait), then the change is taken\n"
            "\t\t\tstaleLater(wait)\n"
            "\t\t} else if hostStale.Swap(false) {\n"
            "\t\t\tstaleRetired(current)\n"
            "\t\t\tgo current.retire()\n"
            "\t\t\tcurrent = nil\n"
            "\t\t}\n"
        )
        for first, second in ((upstream, mobile), (mobile, upstream)):
            with self.subTest(first=first):
                host.write_text(
                    "package plugin\nfunc getLocked(ctx context.Context) (*host, error) {\n"
                    "<<<<<<< ours\n" + first + "=======\n" + second + ">>>>>>> theirs\n"
                    "\t}\n\treturn start(ctx)\n}\n",
                    encoding="utf-8",
                )
                self.assertEqual(
                    "internal/plugin/host.go",
                    sync.auto_resolve_conflict_file(self.repo, "internal/plugin/host.go"),
                )
                merged = host.read_text(encoding="utf-8")
                self.assertNotIn("<<<<<<<", merged)
                bridge = (
                    "\tif androidHostBridgeNeedsRefresh() && current != nil {\n"
                    "\t\tgo current.retire()\n\t\tcurrent = nil\n\t}\n"
                )
                self.assertIn(bridge + upstream + "\t}\n", merged)
                self.assertIn("\treturn start(ctx)\n", merged)
        self.assertIsNone(sync.merge_android_plugin_restart(
            mobile, upstream.replace("staleLater(wait)", "differentPolicy(wait)"),
        ))
        self.assertIsNone(sync.merge_android_plugin_restart(mobile, mobile))

    def test_android_web_handler_keeps_artifact_routes_inside_session_proof(self):
        web = self.repo / "internal/gui/web.go"
        web.parent.mkdir(parents=True)
        web.write_text(
            "package gui\n\nfunc webHandler(port string) {\n"
            "<<<<<<< ours\n"
            "\treturn webCompressed(androidHostEditor(port, key, where, box, page))\n"
            "=======\n"
            '\treturn webCompressed(webArtifactPages(webGuard("magpie_web_"+port, key, where, box, '
            "webArtifactLinks(webOwnPage(page)))))\n"
            ">>>>>>> theirs\n}\n",
            encoding="utf-8",
        )
        self.assertEqual(
            "internal/gui/web.go",
            sync.auto_resolve_conflict_file(self.repo, "internal/gui/web.go"),
        )
        merged = web.read_text(encoding="utf-8")
        self.assertNotIn("<<<<<<<", merged)
        self.assertIn("androidHostEditor(port, key, where, box, webArtifactPages(", merged)
        self.assertIn("webArtifactLinks(webOwnPage(page))", merged)
        self.assertNotIn('webGuard("magpie_web_', merged)

        self.assertIsNone(sync.merge_android_web_artifact_handler(
            "\treturn webCompressed(androidHostEditor(port, key, where, box, page))\n",
            "\treturn webCompressed(webArtifactPages(page))\n",
        ))

    def test_android_backup_merges_agent_files_with_sealed_app_download(self):
        backup = self.repo / "internal/gui/backup.go"
        backup.parent.mkdir(parents=True)
        backup.write_text(
            "package gui\nfunc export() {\n"
            "<<<<<<< ours\n"
            "\t\t\t// AgentFiles: the agents' own settings too (Claude Code's\n"
            "\t\t\t// settings.json, Codex's config.toml, Pi's settings.json)\n"
            "\t\t\tAgentFiles bool\n"
            "=======\n"
            "\t\t\tSink    string // empty/downloads keeps desktop behavior; app returns only sealed bytes\n"
            ">>>>>>> theirs\n}\n",
            encoding="utf-8",
        )
        self.assertEqual("internal/gui/backup.go", sync.auto_resolve_conflict_file(self.repo, "internal/gui/backup.go"))
        merged_backup = backup.read_text(encoding="utf-8")
        self.assertNotIn("<<<<<<<", merged_backup)
        self.assertIn("AgentFiles bool", merged_backup)
        self.assertIn("Sink    string", merged_backup)

        syncfiles = self.repo / "internal/gui/assets/syncfiles.js"
        syncfiles.parent.mkdir(parents=True, exist_ok=True)
        host_download = (
            "      if (window.bootPrefs?.androidHost === true) {\n"
            "        const save = await androidHostBackupDownload(body);\n"
            '        if (androidHostBackupFormActive(ed)) save();\n'
            "        return;\n"
            "      }\n"
        )
        desktop_export = '      const r = await api("backup/export", body);\n'
        upstream_export = (
            '      const r = await api("backup/export", { pass: p1.value, keys: keys.checked, '
            'library: lib.checked, skills: sk.checked, mcp: mcp.checked, memory: mem.checked, '
            'usage: use.checked, signIns: si.checked, moveSignIns: si.checked && mv.checked, '
            'agentFiles: af.checked });\n'
        )
        syncfiles.write_text(
            "const [libAdv, sk, mcp] = libraryParts(lib, { label: mvL, on: si });\n"
            "window.exportForm = function () {\n"
            "  go.onclick = async () => {\n"
            "    try {\n"
            "<<<<<<< ours\n"
            + upstream_export
            + "=======\n"
            "      const body = {\n"
            "        pass: p1.value,\n"
            "        keys: keys.checked,\n"
            "        library: lib.checked,\n"
            "        skills: sk.checked,\n"
            "        mcp: mcp.checked,\n"
            "        memory: mem.checked,\n"
            "        usage: use.checked,\n"
            "        signIns: si.checked,\n"
            "        agentFiles: af.checked,\n"
            "      };\n"
            + host_download + desktop_export + ">>>>>>> theirs\n"
            "    } catch (e) {}\n  };\n};\n",
            encoding="utf-8",
        )
        self.assertEqual(
            "internal/gui/assets/syncfiles.js",
            sync.auto_resolve_conflict_file(self.repo, "internal/gui/assets/syncfiles.js"),
        )
        merged_syncfiles = syncfiles.read_text(encoding="utf-8")
        self.assertNotIn("<<<<<<<", merged_syncfiles)
        self.assertIn(
            "        signIns: si.checked,\n"
            "        moveSignIns: window.bootPrefs?.androidHost !== true && si.checked && mv.checked,\n"
            "        agentFiles: af.checked,\n"
            "      };\n",
            merged_syncfiles,
        )
        self.assertIn(
            "libraryParts(lib, window.bootPrefs?.androidHost === true ? null : { label: mvL, on: si })",
            merged_syncfiles,
        )
        self.assertIn(host_download + desktop_export, merged_syncfiles)
        self.assertIsNone(sync.merge_android_backup_export_handler(
            upstream_export.replace("moveSignIns: si.checked && mv.checked", "unknown: true"),
            "const r = await api(\"backup/export\", body);\n" + host_download,
        ))
        self.assertIsNone(sync.merge_android_backup_export_handler(
            "const r = await api(\"backup/export\", {});\n",
            "const r = await api(\"backup/export\", body);\n",
        ))

    def test_upstream_desktop_keys_and_visitor_routes_stay_guarded(self):
        visitors = "\tif ownCallback(r) || visitorRunOf(r) != nil {\n"
        host = "\tif !mobilepolicy.Enabled && ownCallback(r) {\n"
        self.assertEqual("\tif !mobilepolicy.Enabled && (ownCallback(r) || visitorRunOf(r) != nil) {\n",
                         sync.merge_android_lan_guard(visitors, host))
        self.assertIsNone(sync.merge_android_lan_guard(visitors.replace("ownCallback", "other"), host))
        local = "\tif !remote && !wslKeyed && KeyHere() {\n\t\tif r2, ok := localKeyed(r); ok || appKey {\n"
        guarded = local.replace("if !remote", "if !mobilepolicy.Enabled && !remote")
        old = guarded.replace(" || appKey", "")
        self.assertEqual(guarded, sync.merge_android_lan_guard(local, old))
        self.assertIsNone(sync.merge_android_lan_guard(local.replace("appKey", "unknownKey"), old))

    def test_provider_parse_retains_android_revision_and_upstream_index(self):
        path = "internal/provider/provider.go"
        source = self.repo / path
        source.parent.mkdir(parents=True, exist_ok=True)
        mobile = ("\terr := json.Unmarshal(mobileProviderJSON(bytes.TrimPrefix(b, utf8BOM)), &f)\n"
                  "\tf.mobileRevision = mobileFileRevision(b)\n")
        index = "\tf.inPlace = inPlace(f.Providers)\n"
        conflict = ("<<<<<<< ours\n\terr := json.Unmarshal(bytes.TrimPrefix(b, utf8BOM), &f)\n"
                    + index + "=======\n" + mobile + ">>>>>>> theirs\n")
        source.write_text(conflict)
        self.assertEqual(path, sync.auto_resolve_conflict_file(self.repo, path))
        self.assertEqual(mobile + index, source.read_text())
        source.write_text(conflict.replace("inPlace(f.Providers)", "anotherIndex()"))
        self.assertIsNone(sync.auto_resolve_conflict_file(self.repo, path))

    def test_folded_export_keeps_desktop_results_and_android_download(self):
        helpers = "const usageDaysRow = () => {};\nfunction foldTo(ed, e) {\n}\n"
        bridge = "async function androidHostBackupDownload(body) {\n}\nfunction androidHostBackupFormActive(ed) {\n}\n"
        self.assertEqual(helpers + bridge, sync.merge_android_backup_export_handler(helpers, bridge))
        checks = "    if (!p1.value) return;\n    if (p1.value !== p2.value) return;\n"
        busy = '    go.classList.add("busy");\n    try {\n'
        fields = ("pass: p1.value, keys: keys.checked, library: lib.checked, skills: sk.checked, "
                  "mcp: mcp.checked, memory: mem.checked, usage: use.checked, signIns: si.checked, "
                  "moveSignIns: si.checked && mv.checked, agentFiles: af.checked")
        results = '      const lines = [r.path];\n      if (r.signInsMoved?.length) lines.push("moved");\n'
        desktop = ("  go.onclick = async (e) => {\n" + checks + "    const fold = foldTo(ed, e);\n"
                   + busy + '      const r = await api("backup/export", { ' + fields + ' });\n' + results)
        guarded = fields.replace("moveSignIns: ", "moveSignIns: window.bootPrefs?.androidHost !== true && ")
        mobile = ("  go.onclick = async () => {\n    if (go.disabled) return;\n" + checks
                  + "    go.disabled = true;\n" + busy + "      const body = {\n        "
                  + guarded.replace(", ", ",\n        ") + ",\n      };\n"
                  + "      if (window.bootPrefs?.androidHost === true) {\n"
                  + "        const save = await androidHostBackupDownload(body);\n        return;\n      }\n"
                  + '      const r = await api("backup/export", body);\n'
                  + "      ed.replaceChildren(r.path);\n      if (r.signInsMoved?.length) ed.append(msg);\n")
        merged = sync.merge_android_backup_export_handler(desktop, mobile)
        self.assertTrue(merged.endswith(results))
        self.assertIn("const fold = foldTo(ed, e);", merged)
        self.assertIn("if (go.disabled) return;", merged)
        self.assertIn("moveSignIns: window.bootPrefs?.androidHost !== true", merged)
        self.assertLess(merged.index("await androidHostBackupDownload"), merged.index("await api"))
        self.assertIsNone(sync.merge_android_backup_export_handler(desktop.replace("use.checked", "newField"), mobile))

    def test_finalize_regenerates_from_reviewed_worktree(self):
        _, target_revision, target = self.make_fixture(conflict=True)
        code, report = self.adapt(target_revision)
        self.assertEqual(2, code)
        self.assertEqual("conflict", report["status"])
        applied = self.git(
            "apply",
            "--3way",
            "--index",
            "--whitespace=nowarn",
            str(self.report.parent / "adaptation.patch"),
            check=False,
        )
        self.assertNotEqual(0, applied.returncode)
        (self.repo / "internal/sample.go").write_bytes(target.replace(b'"upstream"', b'"android"'))
        self.git("add", "internal/sample.go")

        finalized_report = self.root / "evidence" / "finalized.json"
        code, result = sync.finalize_upstream(
            lock_path=self.lock_path,
            patch_root=self.patch_root,
            resolved_root=self.repo,
            target_tag="v0.1.4759",
            target_revision=target_revision,
            report_path=finalized_report,
            enforce_android_security=False,
        )
        self.assertEqual(0, code)
        self.assertEqual("finalize", result["mode"])
        manifest = json.loads((self.patch_root / "manifest.json").read_text(encoding="utf-8"))
        lock = sync.LOCK_READER.load_lock(self.lock_path)
        self.assertEqual(target_revision, manifest["sourceRevision"])
        self.assertEqual(target_revision, lock["revision"])
        self.assertEqual("v0.1.4759", lock["tag"])
        self.assertIn('const Value = "android"', manifest["patches"][0]["replacements"][0]["new"])
        self.assertTrue(finalized_report.is_file())
        self.assertTrue((finalized_report.parent / "adaptation.patch").is_file())

    def test_existing_overlay_path_is_a_reported_conflict(self):
        _, target_revision, _ = self.make_fixture(overlay_collision=True)
        code, report = self.adapt(target_revision)
        self.assertEqual(2, code)
        self.assertEqual(["internal/mobilepolicy/enabled.go"], report["conflictFiles"])
        self.assertFalse(report["conflictMarkers"])

    def test_lock_rejects_duplicate_unknown_and_core_mismatch(self):
        valid = self._write_minimal_lock().read_text(encoding="utf-8")
        cases = (
            valid + "extra=value\n",
            valid.replace("tag=v0.1.3781\n", "tag=v0.1.3782\n"),
            valid.replace("revision=", "revision=", 1) + "revision=" + "b" * 40 + "\n",
            valid.replace("coreVersion=0.1.3781-androidhost.4", "coreVersion=0.1.9999-androidhost.4"),
        )
        for index, text in enumerate(cases):
            with self.subTest(index=index):
                self.lock_path.write_text(text, encoding="utf-8")
                with self.assertRaises(sync.LOCK_READER.LockError):
                    sync.LOCK_READER.load_lock(self.lock_path)


class BuildLockContractTests(unittest.TestCase):
    def test_checked_in_package_retains_android_security_surface(self):
        root = sync.ROOT
        manifest = json.loads((root / "patches/mobile/manifest.json").read_text(encoding="utf-8"))
        sources = {
            patch["path"]: patch["replacements"][-1]["new"]
            for patch in manifest["patches"]
        }
        sync.validate_android_security_surface(sources)

    def test_checked_in_lock_and_consumers_are_coherent(self):
        root = sync.ROOT
        lock = sync.LOCK_READER.load_lock(root / "upstream.lock.properties")
        self.assertEqual("v" + lock["version"], lock["tag"])
        self.assertEqual(lock["version"] + lock["coreSuffix"], lock["coreVersion"])
        gradle = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('upstreamLockValue("coreVersion")', gradle)
        self.assertIn('upstreamLockValue("tag")', gradle)
        self.assertIn('upstreamLockValue("revision")', gradle)
        for workflow_name in ("build.yml", "validate.yml"):
            workflow = (root / ".github/workflows" / workflow_name).read_text(encoding="utf-8")
            self.assertIn("scripts/read-upstream-lock.py --format github-output", workflow)
            self.assertIn("steps.upstream.outputs.revision", workflow)
        build = (root / ".github/workflows/build.yml").read_text(encoding="utf-8")
        for machine_field in (
            "Package:",
            "VersionName:",
            "VersionCode:",
            "CoreVersion:",
            "UpstreamTag:",
            "UpstreamRevision:",
            "Commit:",
        ):
            self.assertIn(machine_field, build)
        self.assertEqual(1, build.count("Commit:"))
        self.assertIn('tag="v${version_name}-${GITHUB_SHA:0:8}"', build)
        self.assertIn("upstream_tag=$(python3 scripts/read-upstream-lock.py --get tag)", build)
        self.assertIn("upstream_revision=$(python3 scripts/read-upstream-lock.py --get revision)", build)
        self.assertIn("Exactly the four", (root / "scripts/publish-verified-release.py").read_text(encoding="utf-8"))
        sync_workflow = (root / ".github/workflows/sync-upstream.yml").read_text(encoding="utf-8")
        self.assertIn("MAGPIE_UPSTREAM_SYNC_ENABLED", sync_workflow)
        self.assertIn("default: rikkahub-provider-layout", sync_workflow)
        self.assertNotIn("branches: [main]", sync_workflow)
        self.assertIn("github.event.client_payload.target_tag", sync_workflow)
        self.assertIn("scripts/prepare-upstream-release.py", sync_workflow)
        self.assertIn("scripts/complete-upstream-release.py", sync_workflow)
        self.assertIn("app/build.gradle.kts patches/mobile/manifest.json upstream.lock.properties", sync_workflow)
        self.assertNotIn("gh pr create", sync_workflow)
        self.assertNotIn("--force-with-lease", sync_workflow)


if __name__ == "__main__":
    unittest.main()

#!/usr/bin/env python3
"""Prepare Android release metadata after a successful upstream adaptation."""
from __future__ import annotations

import argparse
import importlib.util
import json
import os
from pathlib import Path
import re
import sys
import tempfile

ROOT = Path(__file__).resolve().parent.parent
MAX_VERSION_CODE = 2_100_000_000
STABLE_TAG = re.compile(r"v[0-9]+(?:\.[0-9]+){2}")
REVISION = re.compile(r"[0-9a-f]{40}")
VERSION_CODE = re.compile(
    r"(?m)^[ \t]*versionCode[ \t]*=[ \t]*(?P<value>[0-9]+)[ \t]*(?://[^\r\n]*)?\r?$"
)
VERSION_NAME = re.compile(
    r'(?m)^[ \t]*versionName[ \t]*=[ \t]*"(?P<value>[^"\r\n]*)"[ \t]*(?://[^\r\n]*)?\r?$'
)


class PreparationError(ValueError):
    """Release metadata could not be prepared without guessing or losing data."""


def load_lock_reader():
    path = Path(__file__).with_name("read-upstream-lock.py")
    spec = importlib.util.spec_from_file_location("prepare_upstream_lock_reader", path)
    if spec is None or spec.loader is None:
        raise PreparationError("cannot load upstream lock reader")
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


LOCK_READER = load_lock_reader()


def read_text(path: Path, *, optional: bool = False) -> tuple[bytes | None, str]:
    try:
        data = path.read_bytes()
    except FileNotFoundError:
        if optional:
            return None, ""
        raise PreparationError(f"required metadata file is missing: {path}") from None
    except OSError:
        raise PreparationError(f"cannot read metadata file: {path}") from None
    try:
        return data, data.decode("utf-8")
    except UnicodeDecodeError:
        raise PreparationError(f"metadata file is not UTF-8: {path}") from None


def android_version(gradle: str) -> tuple[re.Match[str], re.Match[str], int, str, str | None]:
    code_matches = list(VERSION_CODE.finditer(gradle))
    name_matches = list(VERSION_NAME.finditer(gradle))
    assignments = (
        len(re.findall(r"(?m)^[ \t]*versionCode[ \t]*=", gradle)),
        len(re.findall(r"(?m)^[ \t]*versionName[ \t]*=", gradle)),
    )
    if assignments != (1, 1) or len(code_matches) != 1 or len(name_matches) != 1:
        raise PreparationError("Gradle must define exactly one literal versionCode and versionName")
    code_match, name_match = code_matches[0], name_matches[0]
    code = int(code_match["value"])
    if not 1 <= code <= MAX_VERSION_CODE:
        raise PreparationError("Android versionCode must be between 1 and 2100000000")
    name = name_match["value"]
    mobile_version, separator, upstream_tag = name.partition("-upstream-")
    if not re.fullmatch(r"[0-9]+(?:\.[0-9]+){2}", mobile_version):
        raise PreparationError("Android versionName must start with a three-component mobile version")
    if separator and STABLE_TAG.fullmatch(upstream_tag) is None:
        raise PreparationError("Android versionName has an invalid upstream suffix")
    return code_match, name_match, code, mobile_version, upstream_tag if separator else None


def release_notes(
    *,
    version_name: str,
    version_code: int,
    previous_tag: str,
    previous_revision: str,
    lock: dict[str, str],
) -> str:
    return "\n".join((
        f"## Magpie-Mobile {version_name}（自动同步候选）",
        "",
        f"- 上游核心：`{previous_tag}` → `{lock['tag']}`。",
        f"- 上游 revision：`{previous_revision}` → `{lock['revision']}`。",
        f"- Android 宿主核心：`{lock['coreVersion']}`；应用 versionName `{version_name}`，versionCode `{version_code}`。",
        "- 自动适配保留维护分支既有 Android 宿主策略；实际兼容性以候选提交的 Actions 结果为准。",
        "- 自动发布门禁：候选提交须通过 GitHub Actions 的同提交最新 Validation attempt，"
        "其中 `regression` 与 `runtime-emulator` 均实际成功；固定签名、APK／核心载荷与发布附件 SHA-256 核对无误后方可发布 Release。"
        "任何验证失败均停止发布。",
        "",
        "",
    ))


def atomic_write(path: Path, data: bytes) -> None:
    mode = path.stat().st_mode & 0o777 if path.exists() else 0o644
    descriptor, temporary = tempfile.mkstemp(prefix=".upstream-release-", dir=path.parent)
    try:
        with os.fdopen(descriptor, "wb") as stream:
            stream.write(data)
            stream.flush()
            os.fsync(stream.fileno())
        os.chmod(temporary, mode)
        os.replace(temporary, path)
    finally:
        if os.path.exists(temporary):
            os.unlink(temporary)


def write_metadata(updates: dict[Path, tuple[bytes | None, bytes]]) -> None:
    for path, (before, _) in updates.items():
        current = path.read_bytes() if path.exists() else None
        if current != before:
            raise PreparationError("release metadata changed during preparation; retry from the current baseline")
    written: list[Path] = []
    try:
        for path, (before, after) in updates.items():
            if before != after:
                atomic_write(path, after)
                written.append(path)
    except OSError:
        for path in reversed(written):
            before, _ = updates[path]
            if before is None:
                path.unlink(missing_ok=True)
            else:
                atomic_write(path, before)
        raise PreparationError("could not write release metadata; previous contents were restored") from None


def prepare_release(
    *,
    root: Path = ROOT,
    previous_tag: str,
    previous_revision: str,
) -> dict[str, object]:
    if STABLE_TAG.fullmatch(previous_tag) is None:
        raise PreparationError("previous tag must be a stable vX.Y.Z tag")
    if REVISION.fullmatch(previous_revision) is None:
        raise PreparationError("previous revision must be a lowercase 40-character Git SHA")
    root = Path(root).resolve()
    try:
        lock = LOCK_READER.load_lock(root / "upstream.lock.properties")
    except ValueError as error:
        raise PreparationError(f"invalid upstream lock: {error}") from None
    current_version = tuple(int(part) for part in previous_tag[1:].split("."))
    target_version = tuple(int(part) for part in lock["version"].split("."))
    if target_version < current_version:
        raise PreparationError("upstream lock must not downgrade the previous tag")
    if previous_tag == lock["tag"] and previous_revision != lock["revision"]:
        raise PreparationError("unchanged upstream tag has a different revision")

    gradle_path = root / "app/build.gradle.kts"
    notes_path = root / "RELEASE_NOTES.md"
    gradle_before, gradle = read_text(gradle_path)
    notes_before, existing_notes = read_text(notes_path, optional=True)
    code_match, name_match, version_code, mobile_version, current_tag = android_version(gradle)
    if current_tag is not None and current_tag not in {previous_tag, lock["tag"]}:
        raise PreparationError("Android versionName upstream suffix disagrees with both source and target tags")
    already_prepared = current_tag == lock["tag"]
    if previous_tag == lock["tag"] and not already_prepared:
        raise PreparationError("unchanged upstream lock disagrees with Android versionName")
    if not already_prepared:
        if version_code == MAX_VERSION_CODE:
            raise PreparationError("Android versionCode would exceed 2100000000")
        version_code += 1
        major, minor, patch = mobile_version.split(".")
        mobile_version = f"{major}.{minor}.{int(patch) + 1}"
    version_name = f"{mobile_version}-upstream-{lock['tag']}"
    for match, replacement in sorted(
        ((code_match, str(version_code)), (name_match, version_name)),
        key=lambda item: item[0].start("value"),
        reverse=True,
    ):
        gradle = gradle[:match.start("value")] + replacement + gradle[match.end("value"):]

    notes = existing_notes
    if previous_tag != lock["tag"]:
        entry = release_notes(
            version_name=version_name,
            version_code=version_code,
            previous_tag=previous_tag,
            previous_revision=previous_revision,
            lock=lock,
        )
        if not existing_notes.startswith(entry):
            if existing_notes.startswith(entry.splitlines()[0] + "\n"):
                raise PreparationError("existing automatic release notes disagree with the requested transition")
            notes = entry + existing_notes
    updates = {
        gradle_path: (gradle_before, gradle.encode("utf-8")),
    }
    if previous_tag != lock["tag"]:
        updates[notes_path] = (notes_before, notes.encode("utf-8"))
    changed = any(before != after for before, after in updates.values())
    write_metadata(updates)
    return {
        "schemaVersion": 1,
        "status": "prepared" if changed else "already_prepared",
        "changed": changed,
        "versionUpdated": not already_prepared,
        "versionCode": version_code,
        "versionName": version_name,
        "previousTag": previous_tag,
        "previousRevision": previous_revision,
        "targetTag": lock["tag"],
        "targetRevision": lock["revision"],
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument("--previous-tag", required=True)
    parser.add_argument("--previous-revision", required=True)
    parser.add_argument("--format", choices=("json", "github-output"), default="json")
    args = parser.parse_args(argv)
    try:
        result = prepare_release(
            root=args.root,
            previous_tag=args.previous_tag,
            previous_revision=args.previous_revision,
        )
        if args.format == "github-output":
            print("version_code=" + str(result["versionCode"]))
            print("version_name=" + str(result["versionName"]))
            print("changed=" + str(result["changed"]).lower())
        else:
            print(json.dumps(result, indent=2, ensure_ascii=False, sort_keys=True))
        return 0
    except (PreparationError, OSError) as error:
        print(f"upstream release preparation rejected: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())

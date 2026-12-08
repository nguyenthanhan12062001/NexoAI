#!/usr/bin/env python3
"""
NexoAI Version & Git History Validator + Changelog Generator.
Enforces monotonic versionCode, immutable published version identities,
separate Stable/Beta channels, and allows changelog-only updates for past versions.
"""

import argparse
import json
import os
import re
import subprocess
import sys
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple


SEMVER_STABLE_RE = re.compile(r"^\d+\.\d+\.\d+$")
SEMVER_BETA_RE = re.compile(r"^\d+\.\d+\.\d+-beta\.\d+$")


def run_git(repo_root: Path, args: List[str]) -> Tuple[int, str, str]:
    proc = subprocess.run(
        ["git", *args],
        cwd=str(repo_root),
        capture_output=True,
        text=True,
        encoding="utf-8",
    )
    return proc.returncode, proc.stdout.strip(), proc.stderr.strip()


def has_git_repo(repo_root: Path) -> bool:
    code, out, _ = run_git(repo_root, ["rev-parse", "--is-inside-work-tree"])
    return code == 0 and out == "true"


def is_shallow_repo(repo_root: Path) -> bool:
    code, out, _ = run_git(repo_root, ["rev-parse", "--is-shallow-repository"])
    return code == 0 and out == "true"


def load_json_file(path: Path) -> Dict[str, Any]:
    if not path.exists():
        raise ValueError(f"Missing required file: {path}")
    with path.open("r", encoding="utf-8") as f:
        return json.load(f)


def validate_channel_entry(entry: Dict[str, Any], channel: str, errors: List[str]) -> None:
    vname = entry.get("versionName", "")
    vcode = entry.get("versionCode")
    min_code = entry.get("minSupportedVersionCode")
    tag = entry.get("tag", "")

    if not isinstance(vcode, int) or vcode < 1:
        errors.append(f"[{channel}] versionCode must be a positive integer, got: {vcode!r}")
    if not isinstance(min_code, int) or min_code < 1:
        errors.append(f"[{channel}] minSupportedVersionCode must be >= 1, got: {min_code!r}")
    elif isinstance(vcode, int) and min_code > vcode:
        errors.append(f"[{channel}] minSupportedVersionCode ({min_code}) cannot exceed versionCode ({vcode})")

    if channel == "stable":
        if not SEMVER_STABLE_RE.match(vname):
            errors.append(f"[stable] versionName '{vname}' must match X.Y.Z")
    elif channel == "beta":
        if not SEMVER_BETA_RE.match(vname):
            errors.append(f"[beta] versionName '{vname}' must match X.Y.Z-beta.N")

    expected_tag = f"v{vname}"
    if tag != expected_tag:
        errors.append(f"[{channel}] tag '{tag}' must match '{expected_tag}'")


def extract_records(data: Dict[str, Any]) -> List[Dict[str, Any]]:
    records: List[Dict[str, Any]] = []
    for ch in ("stable", "beta"):
        if ch in data and isinstance(data[ch], dict):
            item = dict(data[ch])
            item["channel"] = ch
            records.append(item)
    for h in data.get("history", []):
        if isinstance(h, dict):
            records.append(h)
    return records


def check_current_structure(data: Dict[str, Any]) -> List[str]:
    errors: List[str] = []
    if data.get("schemaVersion") != 1:
        errors.append(f"Unsupported schemaVersion: {data.get('schemaVersion')}")

    stable = data.get("stable")
    beta = data.get("beta")
    if not isinstance(stable, dict):
        errors.append("Missing 'stable' object in version.json")
    else:
        validate_channel_entry(stable, "stable", errors)

    if not isinstance(beta, dict):
        errors.append("Missing 'beta' object in version.json")
    else:
        validate_channel_entry(beta, "beta", errors)

    history = data.get("history")
    if not isinstance(history, list) or not history:
        errors.append("'history' must be a non-empty array in version.json")
        return errors

    seen_codes: Dict[int, str] = {}
    max_code = 0
    for idx, item in enumerate(history):
        ch = item.get("channel")
        vname = item.get("versionName", "")
        vcode = item.get("versionCode")
        tag = item.get("tag", "")
        if ch not in ("stable", "beta"):
            errors.append(f"history[{idx}] invalid channel: {ch!r}")
            continue
        if not isinstance(vcode, int) or vcode < 1:
            errors.append(f"history[{idx}] invalid versionCode: {vcode!r}")
            continue
        if vcode in seen_codes and seen_codes[vcode] != f"{ch}:{vname}":
            errors.append(
                f"Duplicate versionCode {vcode} in history: used by both '{seen_codes[vcode]}' and '{ch}:{vname}'"
            )
        seen_codes[vcode] = f"{ch}:{vname}"
        max_code = max(max_code, vcode)
        if tag != f"v{vname}":
            errors.append(f"history[{idx}] tag '{tag}' mismatches versionName '{vname}'")

    # Active channel checks against history max
    for ch in ("stable", "beta"):
        if isinstance(data.get(ch), dict):
            ch_obj = data[ch]
            ch_status = ch_obj.get("status", "released")
            vcode = ch_obj.get("versionCode", 0)
            vname = ch_obj.get("versionName", "")
            if isinstance(vcode, int) and vcode in seen_codes and seen_codes[vcode] != f"{ch}:{vname}":
                errors.append(
                    f"Channel '{ch}' ({vname}) reuses versionCode {vcode} already assigned to {seen_codes[vcode]}"
                )
            if ch_status == "released":
                matched = [
                    h for h in history if h.get("channel") == ch and h.get("versionName") == vname
                ]
                if not matched:
                    errors.append(f"Released channel '{ch}' ({vname}) must appear in version.json history")
                elif matched[0].get("versionCode") != vcode:
                    errors.append(
                        f"Released channel '{ch}' ({vname}) versionCode {vcode} mismatches history ({matched[0].get('versionCode')})"
                    )

    # Note: stable and beta cannot share the same versionCode if both are released independently
    if (
        isinstance(stable, dict)
        and isinstance(beta, dict)
        and stable.get("status") == "released"
        and beta.get("status") == "released"
        and stable.get("versionCode") == beta.get("versionCode")
        and stable.get("versionName") != beta.get("versionName")
    ):
        errors.append(
            f"Stable ({stable.get('versionName')}) and Beta ({beta.get('versionName')}) cannot share versionCode {stable.get('versionCode')}"
        )

    next_code = data.get("nextVersionCode")
    if not isinstance(next_code, int) or next_code <= max_code:
        errors.append(f"nextVersionCode ({next_code}) must be > max allocated versionCode ({max_code})")

    return errors


def check_git_history(
    repo_root: Path,
    current_data: Dict[str, Any],
    strict_git: bool,
    verify_tag: Optional[str],
    errors: List[str],
    warnings: List[str],
) -> None:
    if not has_git_repo(repo_root):
        msg = "Git repository (.git) not found; historical commit/tag verification skipped."
        if strict_git:
            errors.append(msg)
        else:
            warnings.append(msg)
        return

    if is_shallow_repo(repo_root):
        msg = "Git repository is shallow; fetch full history (fetch-depth: 0) to verify version history."
        if strict_git:
            errors.append(msg)
        else:
            warnings.append(msg)

    code, log_out, err_out = run_git(repo_root, ["log", "--reverse", "--format=%H", "--", "version.json"])
    if code != 0:
        errors.append(f"Failed to read git log for version.json: {err_out}")
        return

    commits = [line.strip() for line in log_out.splitlines() if line.strip()]
    if not commits:
        msg = "version.json has no committed Git history yet."
        if strict_git:
            errors.append(msg)
        else:
            warnings.append(msg)
        return

    # Track historical versionCode -> identity (channel:versionName) & identity -> versionCode
    hist_code_to_id: Dict[int, str] = {}
    hist_id_to_code: Dict[str, int] = {}
    hist_max_code = 0

    for sha in commits:
        c_code, raw_json, _ = run_git(repo_root, ["show", f"{sha}:version.json"])
        if c_code != 0 or not raw_json:
            continue
        try:
            snap = json.loads(raw_json)
        except json.JSONDecodeError:
            continue

        for rec in extract_records(snap):
            ch = rec.get("channel")
            vname = rec.get("versionName")
            vcode = rec.get("versionCode")
            status = rec.get("status", "released")
            if ch not in ("stable", "beta") or not vname or not isinstance(vcode, int):
                continue
            if status == "standby":
                continue
            ident = f"{ch}:{vname}"
            if vcode in hist_code_to_id and hist_code_to_id[vcode] != ident:
                errors.append(
                    f"Historical Git violation at {sha[:7]}: versionCode {vcode} reused by {ident} (was {hist_code_to_id[vcode]})"
                )
            if ident in hist_id_to_code and hist_id_to_code[ident] != vcode:
                errors.append(
                    f"Historical Git violation at {sha[:7]}: {ident} mutated versionCode from {hist_id_to_code[ident]} to {vcode}"
                )
            hist_code_to_id[vcode] = ident
            hist_id_to_code[ident] = vcode
            hist_max_code = max(hist_max_code, vcode)

    # Compare current version.json against accumulated Git history
    for rec in extract_records(current_data):
        ch = rec.get("channel")
        vname = rec.get("versionName")
        vcode = rec.get("versionCode")
        status = rec.get("status", "released")
        if ch not in ("stable", "beta") or not vname or not isinstance(vcode, int):
            continue
        if status == "standby":
            continue
        ident = f"{ch}:{vname}"
        if ident in hist_id_to_code:
            # Existing version: versionCode must remain immutable! (releaseNotes edits are allowed)
            if hist_id_to_code[ident] != vcode:
                errors.append(
                    f"Published version '{ident}' cannot change versionCode ({hist_id_to_code[ident]} -> {vcode})"
                )
        else:
            # New version identity: must NOT reuse an old code and must be strictly higher than max historical code
            if vcode in hist_code_to_id:
                errors.append(
                    f"New version '{ident}' reuses already allocated versionCode {vcode} (previously {hist_code_to_id[vcode]})"
                )
            if vcode <= hist_max_code:
                errors.append(
                    f"New version '{ident}' versionCode ({vcode}) must be strictly greater than historical max ({hist_max_code})"
                )

    # Verify Git tags point to commits whose version.json matches
    _, tags_out, _ = run_git(repo_root, ["tag", "-l", "v*"])
    existing_tags = [t.strip() for t in tags_out.splitlines() if t.strip()]
    for tag in existing_tags:
        if tag.startswith("wf-"):
            continue
        t_code, tag_sha, _ = run_git(repo_root, ["rev-list", "-n", "1", tag])
        if t_code != 0 or not tag_sha:
            errors.append(f"Release tag '{tag}' does not resolve to a valid commit")
            continue
        # Ensure tag points to a commit containing matching versionName in version.json
        j_code, raw_at_tag, _ = run_git(repo_root, ["show", f"{tag_sha}:version.json"])
        if j_code == 0 and raw_at_tag:
            try:
                tag_data = json.loads(raw_at_tag)
                expected_vname = tag.lstrip("v")
                tag_records = extract_records(tag_data)
                if not any(r.get("versionName") == expected_vname for r in tag_records):
                    errors.append(
                        f"Tag '{tag}' points to commit {tag_sha[:7]} whose version.json does not contain '{expected_vname}'"
                    )
            except json.JSONDecodeError:
                errors.append(f"Tag '{tag}' commit {tag_sha[:7]} has invalid version.json")

    if verify_tag:
        t_code, tag_sha, _ = run_git(repo_root, ["rev-list", "-n", "1", verify_tag])
        if t_code != 0 or not tag_sha:
            errors.append(f"Required release tag '{verify_tag}' does not exist")
        else:
            anc_code, _, _ = run_git(repo_root, ["merge-base", "--is-ancestor", tag_sha, "HEAD"])
            if anc_code != 0:
                errors.append(f"Release tag '{verify_tag}' ({tag_sha[:7]}) is not an ancestor of HEAD")


def generate_changelog_markdown(data: Dict[str, Any]) -> str:
    history = data.get("history", [])
    stable_items = [h for h in history if h.get("channel") == "stable"]
    beta_items = [h for h in history if h.get("channel") == "beta"]

    stable_items.sort(key=lambda x: x.get("versionCode", 0), reverse=True)
    beta_items.sort(key=lambda x: x.get("versionCode", 0), reverse=True)

    lines: List[str] = [
        "# Lịch sử phát hành NexoAI (`CHANGELOG.md`)",
        "",
        "> Tài liệu này được sinh tự động từ `version.json` và lịch sử Git hợp lệ. Kênh **Stable** và **Beta** được tách biệt hoàn toàn.",
        "",
        "## Kênh Chính Thức (Stable)",
        "",
    ]

    if not stable_items:
        lines.append("_Chưa có bản phát hành Stable nào._")
        lines.append("")
    else:
        for item in stable_items:
            lines.append(
                f"### v{item.get('versionName')} (versionCode: {item.get('versionCode')}) — {item.get('releaseDate', 'N/A')}"
            )
            notes = str(item.get("releaseNotes", "")).strip()
            for nl in notes.splitlines():
                lines.append(f"- {nl}" if not nl.lstrip().startswith("-") else nl)
            lines.append("")

    lines.extend(["## Kênh Thử Nghiệm (Beta)", ""])
    if not beta_items:
        lines.append("_Chưa có bản Beta độc lập ngoài nhánh Stable hiện tại._")
        lines.append("")
    else:
        for item in beta_items:
            lines.append(
                f"### v{item.get('versionName')} (versionCode: {item.get('versionCode')}) — {item.get('releaseDate', 'N/A')}"
            )
            notes = str(item.get("releaseNotes", "")).strip()
            for nl in notes.splitlines():
                lines.append(f"- {nl}" if not nl.lstrip().startswith("-") else nl)
            lines.append("")

    return "\n".join(lines).rstrip() + "\n"


def main() -> int:
    parser = argparse.ArgumentParser(description="NexoAI version history & changelog manager")
    parser.add_argument("--repo-root", default=".", help="Repository root directory")
    parser.add_argument("--strict-git", action="store_true", help="Fail if .git history is missing or shallow")
    parser.add_argument("--verify-tag", default=None, help="Verify that a specific release tag exists and matches")
    parser.add_argument("--generate-changelog", action="store_true", help="Write CHANGELOG.md from version.json")
    parser.add_argument("--print-channel", choices=["stable", "beta"], default=None, help="Print JSON metadata for channel")
    args = parser.parse_args()

    repo_root = Path(args.repo_root).resolve()
    version_path = repo_root / "version.json"

    try:
        data = load_json_file(version_path)
    except Exception as exc:
        print(f"[ERROR] {exc}", file=sys.stderr)
        return 1

    if args.print_channel:
        ch_data = dict(data.get(args.print_channel, {}))
        ch_data["channel"] = args.print_channel
        ch_data["appId"] = data.get("appId", "com.nexo.officeai")
        print(json.dumps(ch_data, ensure_ascii=False))
        return 0

    errors = check_current_structure(data)
    warnings: List[str] = []
    check_git_history(
        repo_root=repo_root,
        current_data=data,
        strict_git=args.strict_git,
        verify_tag=args.verify_tag,
        errors=errors,
        warnings=warnings,
    )

    for w in warnings:
        print(f"[WARN] {w}")

    if errors:
        for e in errors:
            print(f"[FAIL] {e}", file=sys.stderr)
        return 1

    if args.generate_changelog:
        changelog_text = generate_changelog_markdown(data)
        (repo_root / "CHANGELOG.md").write_text(changelog_text, encoding="utf-8")
        print("[OK] Generated CHANGELOG.md cleanly.")

    print("[OK] version.json & history validation passed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())

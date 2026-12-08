#!/usr/bin/env python3
"""
NexoAI GitHub Workflow Lifecycle Guard & Diff Auditor.
Validates workflow YAML files, compatibility rules, permissions, concurrency,
action pinning, change classification (patch/minor/breaking), and safe rollback steps.
"""

import argparse
import json
import re
import subprocess
import sys
from pathlib import Path
from typing import Any, Dict, List, Optional, Set, Tuple


USES_RE = re.compile(r"^\s*-?\s*uses:\s*([^\s#]+)")
PERM_KEY_RE = re.compile(r"^\s*([a-zA-Z0-9_-]+)\s*:\s*(read|write|none)\s*$")


def run_git(repo_root: Path, args: List[str]) -> Tuple[int, str, str]:
    proc = subprocess.run(
        ["git", *args],
        cwd=str(repo_root),
        capture_output=True,
        text=True,
        encoding="utf-8",
    )
    return proc.returncode, proc.stdout.strip(), proc.stderr.strip()


def validate_yaml_lightweight(path: Path) -> List[str]:
    errors: List[str] = []
    text = path.read_text(encoding="utf-8")
    lines = text.splitlines()

    try:
        import yaml  # type: ignore

        parsed = yaml.safe_load(text)
        if not isinstance(parsed, dict):
            return [f"{path.name}: root YAML must be a mapping"]
        if "jobs" not in parsed:
            errors.append(f"{path.name}: missing top-level 'jobs' key")
        if "on" not in parsed and True not in parsed:  # PyYAML parses bare `on:` as boolean True in YAML 1.1
            errors.append(f"{path.name}: missing top-level 'on' trigger key")
        if "permissions" not in parsed:
            errors.append(f"{path.name}: missing explicit top-level 'permissions' block")
        elif parsed["permissions"] == "write-all":
            errors.append(f"{path.name}: 'permissions: write-all' is prohibited")
        return errors
    except ImportError:
        pass
    except Exception as exc:
        return [f"{path.name}: YAML syntax error: {exc}"]

    # Fallback zero-dependency YAML structural validator
    has_jobs = False
    has_on = False
    has_permissions = False
    for idx, line in enumerate(lines, start=1):
        if "\t" in line:
            errors.append(f"{path.name}:{idx}: tabs are invalid in YAML indentation")
        stripped = line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        if line.startswith("jobs:"):
            has_jobs = True
        elif line.startswith("on:"):
            has_on = True
        elif line.startswith("permissions:"):
            has_permissions = True
            if "write-all" in line:
                errors.append(f"{path.name}:{idx}: 'permissions: write-all' is prohibited")

    if not has_on:
        errors.append(f"{path.name}: missing top-level 'on:' trigger")
    if not has_jobs:
        errors.append(f"{path.name}: missing top-level 'jobs:' block")
    if not has_permissions:
        errors.append(f"{path.name}: missing explicit top-level 'permissions:' block")
    return errors


def inspect_workflow_content(path: Path) -> Dict[str, Any]:
    text = path.read_text(encoding="utf-8")
    uses: List[str] = []
    jobs: List[str] = []
    secrets: Set[str] = set()
    in_jobs = False

    for line in text.splitlines():
        if line.startswith("jobs:"):
            in_jobs = True
            continue
        if in_jobs and line and not line[0].isspace() and ":" in line:
            in_jobs = False
        if in_jobs and re.match(r"^  [a-zA-Z0-9_-]+:\s*$", line):
            jobs.append(line.strip().rstrip(":"))

        m = USES_RE.match(line)
        if m:
            uses.append(m.group(1))

        for sm in re.findall(r"secrets\.([A-Z0-9_]+)", line):
            secrets.add(sm)

    return {
        "hasConcurrency": "concurrency:" in text,
        "uses": uses,
        "jobs": jobs,
        "secrets": sorted(secrets),
    }


def validate_workflows(repo_root: Path) -> int:
    wf_dir = repo_root / ".github" / "workflows"
    meta_path = repo_root / ".github" / "workflow-versions.json"
    errors: List[str] = []
    warnings: List[str] = []

    if not meta_path.exists():
        print("[FAIL] Missing .github/workflow-versions.json", file=sys.stderr)
        return 1

    meta = json.loads(meta_path.read_text(encoding="utf-8"))
    wf_tag_prefix = meta.get("workflowTagPrefix", "wf-v")
    if wf_tag_prefix == "v":
        errors.append("workflowTagPrefix cannot be 'v' (conflicts with app release tags)")

    expected_workflows: Dict[str, Any] = meta.get("workflows", {})
    actual_files = sorted(
        [
            p
            for p in wf_dir.glob("*.y*ml")
            if p.is_file()
        ]
    )
    if not actual_files:
        errors.append("No workflow YAML files found in .github/workflows/")

    actual_rel = {f".github/workflows/{p.name}": p for p in actual_files}

    for rel_path in expected_workflows:
        if rel_path not in actual_rel:
            errors.append(f"Registered workflow in workflow-versions.json is missing on disk: {rel_path}")

    for rel_path, p in actual_rel.items():
        if rel_path not in expected_workflows:
            warnings.append(f"Workflow {rel_path} is not registered in .github/workflow-versions.json")

        errors.extend(validate_yaml_lightweight(p))
        info = inspect_workflow_content(p)
        if not info["jobs"]:
            errors.append(f"{rel_path}: no jobs detected")

        role = expected_workflows.get(rel_path, {}).get("role", "")
        if role.startswith("release") and not info["hasConcurrency"]:
            errors.append(f"{rel_path}: release workflow must declare a 'concurrency:' group to prevent parallel release races")

        for ref in info["uses"]:
            if ref.startswith("./"):
                continue
            if "@" not in ref:
                errors.append(f"{rel_path}: external action '{ref}' must specify a version tag or commit SHA")
            else:
                ver = ref.split("@", 1)[1]
                if ver in ("main", "master", "HEAD"):
                    errors.append(f"{rel_path}: external action '{ref}' uses unstable branch '@{ver}'")

    for w in warnings:
        print(f"[WARN] {w}")
    if errors:
        for e in errors:
            print(f"[FAIL] {e}", file=sys.stderr)
        return 1

    print(f"[OK] Validated {len(actual_files)} workflows against workflow-versions.json (v{meta.get('currentWorkflowVersion')}).")
    return 0


def diff_workflows(repo_root: Path, base_ref: str, head_ref: str) -> int:
    tracked = [".github/workflows", ".github/workflow-versions.json", "scripts/ci", "gradle/versioning.gradle.kts"]
    code, diff_names, err = run_git(repo_root, ["diff", "--name-status", base_ref, head_ref, "--", *tracked])
    if code != 0:
        print(f"[WARN] Could not diff {base_ref}..{head_ref}: {err}")
        return 0

    if not diff_names:
        print(f"[OK] No CI/CD workflow changes between {base_ref} and {head_ref}.")
        return 0

    _, patch_text, _ = run_git(repo_root, ["diff", base_ref, head_ref, "--", *tracked])
    lower = patch_text.lower()

    classification = "patch"
    reasons: List[str] = []

    if any(k in lower for k in ("permissions:", "secrets.", "workflow_call:", "inputs:", "outputs:", "release-stable", "release-beta")):
        classification = "breaking"
        reasons.append("Thay đổi permissions, secrets, workflow_call inputs/outputs hoặc cấu trúc release.")
    elif any(k in lower for k in ("jobs:", "steps:", "uses:", "needs:")):
        classification = "minor"
        reasons.append("Bổ sung hoặc điều chỉnh jobs/steps/action mới.")
    else:
        reasons.append("Tinh chỉnh cấu hình nhỏ hoặc tài liệu.")

    print("### Báo cáo Kiểm toán Vòng đời Workflow")
    print(f"- **So sánh:** `{base_ref}` -> `{head_ref}`")
    print(f"- **Phân loại thay đổi:** `{classification.upper()}`")
    print(f"- **Lý do:** {' '.join(reasons)}")
    print("- **File bị ảnh hưởng:**")
    for line in diff_names.splitlines():
        print(f"  - `{line}`")
    print(f"- **Lệnh Rollback độc lập (không ảnh hưởng source app & tag release):**")
    print(f"  `git checkout {base_ref} -- .github/ scripts/ci/ gradle/versioning.gradle.kts`")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="NexoAI GitHub Workflow Lifecycle Guard")
    parser.add_argument("--repo-root", default=".", help="Repository root")
    sub = parser.add_subparsers(dest="cmd", required=True)

    sub.add_parser("validate", help="Validate all workflow files and workflow-versions.json")

    diff_p = sub.add_parser("diff", help="Compare CI/CD workflows between two Git refs")
    diff_p.add_argument("--base", default="HEAD~1")
    diff_p.add_argument("--head", default="HEAD")

    args = parser.parse_args()
    repo_root = Path(args.repo_root).resolve()

    if args.cmd == "validate":
        return validate_workflows(repo_root)
    if args.cmd == "diff":
        return diff_workflows(repo_root, args.base, args.head)
    return 1


if __name__ == "__main__":
    sys.exit(main())

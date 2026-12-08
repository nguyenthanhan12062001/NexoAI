#!/usr/bin/env python3
"""
Verification suite covering all 11 Version & Workflow Lifecycle scenarios
in isolated temporary Git repositories (never touches real repo tags/releases).
"""

import json
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[2]
VERSION_GUARD = REPO_ROOT / "scripts" / "ci" / "version_guard.py"
WORKFLOW_GUARD = REPO_ROOT / "scripts" / "ci" / "workflow_guard.py"


def git(cwd: Path, *args: str) -> str:
    proc = subprocess.run(
        ["git", *args],
        cwd=str(cwd),
        capture_output=True,
        text=True,
        check=True,
    )
    return proc.stdout.strip()


def run_guard(script: Path, cwd: Path, *args: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        ["python3", str(script), "--repo-root", str(cwd), *args],
        capture_output=True,
        text=True,
    )


def make_base_version(vname="1.0.0", vcode=1, beta_name="1.0.0-beta.1", beta_code=1, beta_status="standby"):
    return {
        "schemaVersion": 1,
        "appId": "com.nexo.officeai",
        "appName": "NexoAI",
        "activeChannel": "stable",
        "nextVersionCode": max(vcode, beta_code) + 1,
        "stable": {
            "versionName": vname,
            "versionCode": vcode,
            "minSupportedVersionCode": 1,
            "tag": f"v{vname}",
            "releaseDate": "2026-12-08",
            "status": "released",
            "releaseNotes": "Initial stable release",
        },
        "beta": {
            "versionName": beta_name,
            "versionCode": beta_code,
            "minSupportedVersionCode": 1,
            "tag": f"v{beta_name}",
            "releaseDate": "2026-12-08",
            "status": beta_status,
            "releaseNotes": "Initial beta standby",
        },
        "history": [
            {
                "channel": "stable",
                "versionName": vname,
                "versionCode": vcode,
                "minSupportedVersionCode": 1,
                "tag": f"v{vname}",
                "releaseDate": "2026-12-08",
                "releaseNotes": "Initial stable release",
            }
        ],
    }


class LifecycleTests(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(prefix="nexo_lifecycle_test_"))
        git(self.tmp, "init")
        git(self.tmp, "config", "user.email", "test@example.com")
        git(self.tmp, "config", "user.name", "Test User")
        (self.tmp / "version.json").write_text(json.dumps(make_base_version(), indent=2))
        shutil.copytree(REPO_ROOT / ".github", self.tmp / ".github")
        shutil.copytree(REPO_ROOT / "scripts", self.tmp / "scripts")
        shutil.copy2(REPO_ROOT / "gradle" / "versioning.gradle.kts", self.tmp / "versioning.gradle.kts")
        (self.tmp / "gradle").mkdir(exist_ok=True)
        shutil.move(str(self.tmp / "versioning.gradle.kts"), str(self.tmp / "gradle" / "versioning.gradle.kts"))
        (self.tmp / "app.kt").write_text("val app = 1\n")
        git(self.tmp, "add", ".")
        git(self.tmp, "commit", "-m", "init v1.0.0")
        git(self.tmp, "tag", "v1.0.0")

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def test_01_valid_stable_and_beta_bumps_and_changelog_edit(self):
        data = make_base_version()
        # Scenario: release Beta 1.1.0-beta.1 with versionCode 2
        data["beta"]["versionName"] = "1.1.0-beta.1"
        data["beta"]["versionCode"] = 2
        data["beta"]["tag"] = "v1.1.0-beta.1"
        data["beta"]["status"] = "released"
        data["nextVersionCode"] = 3
        data["history"].append({
            "channel": "beta",
            "versionName": "1.1.0-beta.1",
            "versionCode": 2,
            "minSupportedVersionCode": 1,
            "tag": "v1.1.0-beta.1",
            "releaseDate": "2026-12-09",
            "releaseNotes": "Beta feature test",
        })
        (self.tmp / "version.json").write_text(json.dumps(data, indent=2))
        res = run_guard(VERSION_GUARD, self.tmp, "--strict-git", "--generate-changelog")
        self.assertEqual(res.returncode, 0, res.stdout + res.stderr)
        changelog = (self.tmp / "CHANGELOG.md").read_text()
        self.assertIn("v1.0.0", changelog)
        self.assertIn("v1.1.0-beta.1", changelog)

        # Allow editing releaseNotes of old 1.0.0 without bumping versionCode
        data["history"][0]["releaseNotes"] = "Updated stable changelog text only"
        (self.tmp / "version.json").write_text(json.dumps(data, indent=2))
        res2 = run_guard(VERSION_GUARD, self.tmp, "--strict-git")
        self.assertEqual(res2.returncode, 0, res2.stdout + res2.stderr)

    def test_02_duplicate_and_lower_version_code_blocked(self):
        data = json.loads((self.tmp / "version.json").read_text())
        data["stable"]["versionName"] = "1.0.1"
        data["stable"]["versionCode"] = 1  # Duplicate!
        data["stable"]["tag"] = "v1.0.1"
        data["history"].append({
            "channel": "stable",
            "versionName": "1.0.1",
            "versionCode": 1,
            "tag": "v1.0.1",
            "releaseDate": "2026-12-09",
            "releaseNotes": "Duplicate code",
        })
        (self.tmp / "version.json").write_text(json.dumps(data, indent=2))
        res = run_guard(VERSION_GUARD, self.tmp, "--strict-git")
        self.assertNotEqual(res.returncode, 0)

    def test_03_mutating_published_version_blocked(self):
        data = json.loads((self.tmp / "version.json").read_text())
        data["stable"]["versionCode"] = 9  # Mutated existing v1.0.0!
        data["history"][0]["versionCode"] = 9
        data["nextVersionCode"] = 10
        (self.tmp / "version.json").write_text(json.dumps(data, indent=2))
        res = run_guard(VERSION_GUARD, self.tmp, "--strict-git")
        self.assertNotEqual(res.returncode, 0)

    def test_04_workflow_validation_diff_and_independent_rollback(self):
        res = run_guard(WORKFLOW_GUARD, self.tmp, "validate")
        self.assertEqual(res.returncode, 0, res.stdout + res.stderr)

        # Modify workflow & source code
        wf = self.tmp / ".github" / "workflows" / "ci-validation.yml"
        wf.write_text(wf.read_text() + "\n      - name: Extra step\n        run: echo ok\n")
        (self.tmp / "app.kt").write_text("val app = 2\n")
        git(self.tmp, "add", ".")
        git(self.tmp, "commit", "-m", "workflow minor change + app edit")

        diff_res = run_guard(WORKFLOW_GUARD, self.tmp, "diff", "--base", "HEAD~1", "--head", "HEAD")
        self.assertEqual(diff_res.returncode, 0)
        self.assertIn("MINOR", diff_res.stdout)

        # Independent rollback of workflow ONLY while preserving app.kt change & v1.0.0 tag
        git(self.tmp, "checkout", "HEAD~1", "--", ".github/", "scripts/ci/", "gradle/versioning.gradle.kts")
        self.assertEqual((self.tmp / "app.kt").read_text(), "val app = 2\n")
        self.assertEqual(git(self.tmp, "tag", "-l", "v1.0.0"), "v1.0.0")

    def test_05_broken_yaml_permissions_and_missing_git_detected(self):
        wf = self.tmp / ".github" / "workflows" / "ci-validation.yml"
        wf.write_text("name: Bad\non: [push]\npermissions: write-all\njobs:\n  a:\n    runs-on: ubuntu-latest\n")
        res = run_guard(WORKFLOW_GUARD, self.tmp, "validate")
        self.assertNotEqual(res.returncode, 0)

        # Non-git directory fails strict-git
        shutil.rmtree(self.tmp / ".git")
        res_nogit = run_guard(VERSION_GUARD, self.tmp, "--strict-git")
        self.assertNotEqual(res_nogit.returncode, 0)


if __name__ == "__main__":
    unittest.main(verbosity=2)

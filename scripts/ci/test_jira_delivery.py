"""Synthetic GitHub events, merges and Jira responses. No CLI credentials needed."""
import contextlib
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

import jira_delivery as delivery

HEAD, MERGE, TIP = "1" * 40, "2" * 40, "3" * 40


class Metadata(unittest.TestCase):
    def test_only_task_keys_are_accepted(self):
        for title in ("Entrega", "AGAST-42", "GAST-1", "GAST-01", "GAST-0", "GAST-3x",
                      "GAST-22-1", "GAST-9_", "gast-51", "GAST-1 e GAST-42"):
            with self.subTest(title=title), self.assertRaises(delivery.CheckError):
                delivery.tasks(title)
        self.assertEqual(delivery.tasks("GAST-51, GAST-55 (GAST-51)"), ["GAST-51", "GAST-55"])

    @patch.object(delivery, "run", side_effect=AssertionError("offline"))
    def test_event_never_uses_credentials_or_prints_the_payload(self, _):
        with tempfile.TemporaryDirectory() as folder, patch.dict(os.environ, {}, clear=True):
            path = Path(folder, "event.json")
            os.environ.update(GITHUB_EVENT_NAME="pull_request", GITHUB_ACTIONS="true", GITHUB_EVENT_PATH=str(path))
            for base, title, ok in (("main", "GAST-55", True), ("docs/fundacao", "texto", True),
                                    ("main", "NUNCA-EXIBIR", False)):
                path.write_text(json.dumps({"pull_request": {"base": {"ref": base}, "title": title}}))
                if ok:
                    delivery.check_event()
                else:
                    with self.assertRaises(delivery.CheckError) as error:
                        delivery.check_event()
                    self.assertNotIn(title, str(error.exception))
            path.write_text("{}")
            with self.assertRaises(KeyError):
                delivery.check_event()
            del os.environ["GITHUB_ACTIONS"]
            delivery.check_event()

    def test_command_failures_do_not_disclose_remote_output(self):
        with patch.object(subprocess, "run", return_value=subprocess.CompletedProcess([], 1, "PRIVATE", "PRIVATE")):
            with self.assertRaises(delivery.CheckError) as error:
                delivery.run("twg", "PRIVATE")
            self.assertNotIn("PRIVATE", str(error.exception))


class Reconciliation(unittest.TestCase):
    def setUp(self):
        self.job = {"workflowName": "CI Gastos", "name": "Portão de qualidade", "status": "COMPLETED",
                    "conclusion": "SUCCESS", "detailsUrl": delivery.URL + "/actions/runs/42/job/70"}
        self.pr = {"number": 12, "title": "GAST-55 · texto sintético", "baseRefName": "main",
                   "state": "MERGED", "headRefOid": HEAD, "headRefName": "codex/exemplo", "mergeCommit": {"oid": MERGE},
                   "statusCheckRollup": [self.job]}
        self.pull = {"number": 12, "base": {"ref": "main"}, "head": {"sha": HEAD}}
        self.ci = {"pull_requests": [self.pull], "head_branch": "codex/exemplo",
                   "head_repository": {"full_name": delivery.REPO},"repository": {"full_name": delivery.REPO}, "id": 42, "status": "completed",
                   "path": ".github/workflows/ci.yml", "head_sha": HEAD, "event": "pull_request",
                   "conclusion": "success"}
        self.item = {"key": "GAST-55", "project": {"key": "GAST"}, "url": f"https://{delivery.SITE}/browse/GAST-55",
                     "priority": {"name": "High"}, "status": {"name": "Testes"}, "parent": {"key": "GAST-1"},
                     "labels": ["gastos"], "remoteLinks": []}
        self.parents = f"{MERGE} {'4' * 40} {HEAD}"
        self.message = "Merge pull request #12 from test/example\nGAST-55 Exemplo"
        self.history = f"{MERGE} Merge pull request #12 from test/example"
        self.writes = []
        self.persist = True
        self.ancestor = True
        for context in (patch.dict(os.environ, {}, clear=True), patch.object(delivery, "run", self.fake_run),
                        contextlib.redirect_stdout(io.StringIO())):
            self.enterContext(context)

    def fake_run(self, *argv):
        if argv[0] == "git":
            if "--format=%s%n%b" in argv:
                return self.message
            if "log" in argv:
                return self.history
            if "merge-base" in argv:
                self.assertEqual(argv[-2:], (MERGE, TIP))
                if not self.ancestor:
                    raise delivery.CheckError("not on main")
                return ""
            self.assertIn("rev-list", argv)
            return self.parents
        if argv[0] == "gh":
            if argv[1] == "pr":
                self.assertIn("github.com/" + delivery.REPO, argv)
                return json.dumps(self.pr)
            if argv[-1].endswith("/branches/main"):
                return json.dumps({"commit": {"sha": TIP}})
            if "pulls?state=all" in argv[-1]:
                self.assertIn("codex%2Fexemplo&per_page=2", argv[-1])
                return json.dumps(self.associations)
            self.assertEqual(argv[-1], f"repos/{delivery.REPO}/actions/runs/42")
            return json.dumps(self.ci)
        self.assertEqual(argv[:3], ("twg", "jira", "workitem"))
        self.assertEqual(argv[argv.index("--site") + 1], delivery.SITE)
        self.assertEqual(argv[argv.index("--profile") + 1], "personal")
        if argv[3] == "get":
            self.assertIn("--remote-links", argv)
            return json.dumps({"data": [self.item]})
        self.assertEqual(argv[3:5], ("link", "pr"))
        self.writes.append(argv)
        self.assertNotIn("sintético", " ".join(argv))
        if self.persist:
            def get(key):
                return argv[argv.index("--" + key) + 1]
            self.item["remoteLinks"] = [{"globalId": get("global-id"), "object": {
                "url": get("target"), "title": get("title"), "summary": get("summary")}}]
        return json.dumps({"data": {"ok": True}})

    def invoke(self, *args):
        with patch.object(sys, "argv", ["jira_delivery.py", "--profile", "personal", *args]):
            return delivery.main()

    def record(self):
        return self.invoke("--pr", "12", "--record", "GAST-55")

    def test_two_computers_can_repeat_the_same_operation(self):
        self.assertEqual(self.invoke("--recent", "1"), 1)
        self.assertEqual(self.invoke("--pr", "12"), 1)
        self.assertFalse(self.writes)
        self.assertEqual(self.record(), 0)
        self.assertEqual(self.record(), 0)
        self.assertEqual(self.invoke("--recent", "1"), 0)
        self.assertEqual(len(self.writes), 1)
        self.assertIn("gastos-main-pr-12", self.writes[0])
        self.assertIn(delivery.URL + "/pull/12", self.writes[0])
        self.assertIn(MERGE, self.item["remoteLinks"][0]["object"]["summary"])
        self.assertEqual(self.item["status"]["name"], "Testes")

    def test_rejects_wrong_pr_ci_or_issue_without_writing(self):
        cases = [(self.pr, "number", 13), (self.pr, "baseRefName", "other"), (self.pr, "state", "OPEN"),
                 (self.pr, "title", "GAST-55 GAST-57"), (self.pr, "statusCheckRollup", []),
                 (self.job, "conclusion", "FAILURE"), (self.job, "detailsUrl", "https://example.invalid"),
                 (self.ci, "id", 3), (self.ci, "head_sha", TIP), (self.ci, "path", "other"),
                 (self.ci, "event", "push"), (self.ci, "conclusion", "cancelled"),
                 (self.item, "parent", {"key": "GAST-2"}), (self.item, "key", "GAST-2"),
                 (self.item, "labels", []), (self.item, "labels", "sem-gastos"),
                 (self.item, "remoteLinks", {}), (self.item, "remoteLinks", ""),
                 (self.item, "remoteLinks", [{"object": {}}]), (self.item, "status", {"name": " "}),
                 (self.item, "url", "https://example.invalid/browse/GAST-55"),
                 (self.item, "project", {"key": "OTHER"}), (self.item, "priority", {"name": ""})]
        for obj, key, value in cases:
            with self.subTest(field=key), patch.dict(obj, {key: value}), self.assertRaises(delivery.CheckError):
                self.record()
        self.assertFalse(self.writes)

    def test_refuses_other_history_and_non_standard_merges(self):
        for history in ("", f"{HEAD} Merge pull request #12 from test/example", f"{MERGE} Direct commit"):
            self.history = history
            with contextlib.redirect_stderr(io.StringIO()):
                if history.startswith(HEAD):
                    self.assertEqual(self.invoke("--recent", "1"), 2)
                else:
                    with self.assertRaises(delivery.CheckError):
                        self.invoke("--recent", "1")
        self.parents = f"{MERGE} {HEAD} {TIP}"
        with self.assertRaises(delivery.CheckError):
            self.record()
        self.ancestor = False
        with self.assertRaises(delivery.CheckError):
            self.record()
        self.assertFalse(self.writes)

    def test_run_must_belong_to_one_pull_request_even_after_merge(self):
        for other in ({"number": 999}, {"head": {"sha": TIP}}, {"base": {"ref": "docs/fundacao"}}):
            with patch.dict(self.pull, other), self.assertRaises(delivery.CheckError):
                self.record()
        self.ci["pull_requests"] = []
        for candidates in ([], [self.pull, self.pull], [{**self.pull, "number": 5}]):
            self.associations = candidates
            with self.assertRaises(delivery.CheckError):
                self.record()
        self.assertFalse(self.writes)
        self.associations = [self.pull]
        self.assertEqual(self.record(), 0)

    def test_changed_title_cannot_reassign_an_old_delivery(self):
        self.message = "Merge pull request #12 from test/example\nGAST-60 Exemplo"
        with self.assertRaises(delivery.CheckError):
            self.record()
        self.assertFalse(self.writes)

    def test_audit_reports_all_issues_after_a_legacy_title(self):
        self.history += "\n" + HEAD + " Merge pull request #11 from test/previous"
        with patch.object(delivery, "reconcile", side_effect=[delivery.CheckError("legacy"), True]) as verify:
            with contextlib.redirect_stderr(io.StringIO()):
                self.assertEqual(self.invoke("--recent", "2"), 2)
            self.assertEqual(verify.call_count, 2)

    def test_refuses_to_overwrite_a_different_link(self):
        self.item["remoteLinks"] = [{"globalId": "gastos-main-pr-12", "object": {"url": "different"}}]
        with self.assertRaises(delivery.CheckError):
            self.record()
        self.assertFalse(self.writes)

    def test_requires_the_complete_write_flag(self):
        with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit) as error:
            self.invoke("--pr", "12", "--reco", "GAST-55")
        self.assertEqual(error.exception.code, 2)
        self.assertFalse(self.writes)

    def test_refuses_unconfirmed_and_ambiguous_changes(self):
        for args in (("--pr", "12", "--record", "GAST-1"), ("--recent", "1", "--record", "GAST-55")):
            with self.assertRaises(delivery.CheckError):
                self.invoke(*args)
        with patch.dict(os.environ, {"CI": "true"}), self.assertRaises(delivery.CheckError):
            self.record()
        self.assertFalse(self.writes)
        self.persist = False
        with self.assertRaises(delivery.CheckError):
            self.record()
        self.assertEqual(len(self.writes), 1)


if __name__ == "__main__":
    unittest.main()

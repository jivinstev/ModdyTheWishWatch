#!/usr/bin/env python3
"""The gate tools' own tests (docs/GATE_B.md). No game server, no network: `python3 tools/gate/test_gate.py`."""
from __future__ import annotations

import os
import shutil
import sys
import tempfile
import types
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import gatelib as g  # noqa: E402
import history  # noqa: E402
import issues  # noqa: E402
import nightly  # noqa: E402
import run  # noqa: E402
import covmap  # noqa: E402
import selection  # noqa: E402
import release  # noqa: E402


def write(root: str, rel: str, text: str) -> None:
    g.write_text(os.path.join(root, rel), text)


HOLDER = """package x;
@GameTestHolder(%s)
public class %s {
    /** a {@code @GameTest} in a comment is not a test */
    // @GameTest
    String s = "@GameTest";
%s}
"""


def holder(ns: str, cls: str, n: int) -> str:
    return HOLDER % (ns, cls, "".join("    @GameTest(template = \"empty_test\")\n    public static void t%d(H h) {}\n" % i
                                      for i in range(n)))


class TierScan(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.mkdtemp()
        j = os.path.join("src", "main", "java", "x")
        write(self.root, os.path.join(j, "AGameTest.java"), holder("GateShards.CI", "AGameTest", 2))
        write(self.root, os.path.join(j, "BGameTest.java"), holder("ModdingFromAModMod.MODID", "BGameTest", 3))
        write(self.root, os.path.join(j, "CGameTest.java"), holder("\"moddingfromamod\"", "CGameTest", 1))
        write(self.root, os.path.join(j, "Helper.java"), "class Helper { /* @GameTestHolder(GateShards.CI) */ }\n")

    def tearDown(self):
        shutil.rmtree(self.root)

    def test_counts_only_real_tests_and_reads_every_spelling_of_a_shard(self):
        t = g.scan_tier(self.root)
        self.assertEqual(sorted(t), ["AGameTest", "BGameTest", "CGameTest"], "a holder in a comment is no holder")
        self.assertEqual(t["AGameTest"], {"ns": "moddingfromamod_ci", "tests": 2, "path": "src/main/java/x/AGameTest.java"})
        self.assertEqual(t["BGameTest"]["ns"], "moddingfromamod")
        self.assertEqual(t["CGameTest"]["ns"], "moddingfromamod")
        self.assertEqual(t["BGameTest"]["tests"], 3, "comments and string literals are not tests")

    def test_a_shard_list_picks_its_namespaces(self):
        t = g.scan_tier(self.root)
        self.assertEqual(sorted(g.tier_classes(t, "ci")), ["AGameTest"])
        self.assertEqual(sorted(g.tier_classes(t, "ci,default")), ["AGameTest", "BGameTest", "CGameTest"])
        self.assertEqual(sorted(g.tier_classes(t, "all")), ["AGameTest", "BGameTest", "CGameTest"])
        with self.assertRaises(ValueError):
            g.tier_classes(t, "trains")


class Splitting(unittest.TestCase):
    CLASSES = {"A": {"tests": 30}, "B": {"tests": 1}, "C": {"tests": 10}, "D": {"tests": 10}, "E": {"tests": 2}}

    def test_every_class_lands_in_exactly_one_job_and_the_split_is_deterministic(self):
        s1 = g.split_classes(self.CLASSES, 3)
        s2 = g.split_classes(dict(reversed(list(self.CLASSES.items()))), 3)
        self.assertEqual(s1, s2, "the same classes give the same split, whatever order they came in")
        flat = [c for part in s1 for c in part]
        self.assertEqual(sorted(flat), sorted(self.CLASSES))
        self.assertEqual(len(flat), len(set(flat)))

    def test_measured_costs_outweigh_test_counts(self):
        s = g.split_classes(self.CLASSES, 2, {"B": 1000.0})
        self.assertIn(["B"], s, "a class measured at 1000 s takes a job to itself")

    def test_job_zero_takes_every_class_the_others_were_not_given(self):
        split = [["A"], ["B", "C"], ["D"]]
        self.assertEqual(g.job_filter(split, 0), ([], ["B", "C", "D"]))
        self.assertEqual(g.job_filter(split, 1), (["B", "C"], []))
        self.assertEqual(g.job_filter([["A", "B"]], 0), ([], []), "one job is the unfiltered tier")

    def test_never_more_jobs_than_classes(self):
        self.assertEqual(len(g.split_classes({"A": {"tests": 1}}, 4)), 1)


class Trees(unittest.TestCase):
    def test_docs_and_workflows_do_not_change_the_gate_tree_and_code_does(self):
        base = [("src/main/java/A.java", "1"), ("build.gradle", "2"), ("docs/X.md", "3"), ("README.md", "4")]
        h = g.gate_tree_of_listing(base)
        self.assertEqual(h, g.gate_tree_of_listing(base[:2] + [("docs/X.md", "9"), ("README.md", "9"),
                                                              (".github/workflows/ci.yml", "9"),
                                                              ("src/test/java/T.java", "9")]))
        self.assertNotEqual(h, g.gate_tree_of_listing([("src/main/java/A.java", "5")] + base[1:]))
        self.assertNotEqual(h, g.gate_tree_of_listing(base + [("corpus/new.json", "6")]))
        self.assertNotEqual(h, g.gate_tree_of_listing(base + [("src/main/resources/data/x.json", "6")]))
        self.assertTrue(g.gate_relevant("docs.gradle"), "only the docs/ directory, not a name that starts with it")


LOG_OK = "x\ngt-adapter: 3 tests found\n[Server thread/INFO]: All 4 required tests passed :)\n"
LOG_RED = "gt-adapter: 3 tests found\n[Server thread/INFO]: 1 required tests failed :(\n"


def rec(names, failed=(), registered=None, vanilla=True):
    tests = [{"name": n, "passed": n not in failed, "required": True, "seconds": 1.0, "batch": "b"} for n in names]
    if vanilla:
        tests.append({"name": "minecraft:always_pass", "passed": True, "required": False, "seconds": 0.0})
    return {"tests": tests, "registered": len(names) if registered is None else registered,
            "startedUtc": "2026-11-25T09:23:00Z"}


IDS = ["moddingfromamod:agametest.t0", "moddingfromamod:agametest.t1", "moddingfromamod:bgametest.t0"]


class OneAttempt(unittest.TestCase):
    def test_a_log_tells_finished_from_not(self):
        self.assertEqual(g.parse_log(LOG_OK)["required"], 4)
        self.assertTrue(g.parse_log(LOG_OK)["passed"])
        self.assertFalse(g.parse_log(LOG_RED)["passed"])
        self.assertIsNone(g.parse_log("BUILD SUCCESSFUL")["result"], "no result line: the server never ran the tests")

    def test_a_clean_attempt_has_no_problem_and_the_vanilla_test_is_not_ours(self):
        a = {"log": g.parse_log(LOG_OK), "record": rec(IDS), "timedOut": False}
        self.assertEqual(run.check_attempt(a, ["AGameTest", "BGameTest"], ["AGameTest", "BGameTest"]), [])

    def test_a_server_that_ran_less_than_it_registered_or_skipped_a_class_is_not_trusted(self):
        a = {"log": g.parse_log(LOG_OK), "record": rec(IDS[:2], registered=3), "timedOut": False}
        p = run.check_attempt(a, ["AGameTest", "BGameTest"], ["AGameTest", "BGameTest"])
        self.assertTrue(any("registered 3 tests and ran 2" in x for x in p), p)
        self.assertTrue(any("BGameTest" in x for x in p), "a class this job was given that ran nothing is named")

    def test_a_red_logs_number_counts_the_failures(self):
        a = {"log": g.parse_log("1 required tests failed"), "record": rec(IDS, failed=[IDS[0]]), "timedOut": False}
        self.assertEqual(run.check_attempt(a, [], ["AGameTest", "BGameTest"]), [])
        a = {"log": g.parse_log("2 required tests failed"), "record": rec(IDS, failed=[IDS[0]]), "timedOut": False}
        self.assertEqual(len(run.check_attempt(a, [], ["AGameTest", "BGameTest"])), 1)

    @unittest.skipIf(os.name == "nt", "the stubs are POSIX shell scripts")
    def test_the_no_python_stubs_fail_and_say_they_were_started(self):
        import subprocess
        d = tempfile.mkdtemp()
        try:
            stubs = run.no_python_stubs(d)
            env = dict(os.environ, PATH=stubs + os.pathsep + os.environ.get("PATH", ""))
            out = subprocess.run(["python3", "-c", "print(1)"], env=env, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
            self.assertEqual(out.returncode, 127)
            self.assertEqual(len(run.python_started(d)), 1)
            self.assertIn("python3 -c print(1)", run.python_started(d)[0])
        finally:
            shutil.rmtree(d)

    def test_a_failed_build_says_what_gradle_said(self):
        log = "x\n* What went wrong:\nCould not resolve all artifacts\n> 429\n\n* Try:\n> --stacktrace\n"
        self.assertEqual(run.gradle_error(log), "* What went wrong:\nCould not resolve all artifacts\n> 429")
        self.assertIn("error: cannot find symbol", run.gradle_error("A.java:3: error: cannot find symbol\n"))

    def test_only_a_run_that_never_started_for_want_of_a_download_is_run_again(self):
        self.assertTrue(run.never_started("> Could not resolve all artifacts\nReceived status code 429 from server"))
        self.assertFalse(run.never_started("gt-adapter: 3 tests found\nCould not GET x"), "a server that ran is not")
        self.assertFalse(run.never_started("error: cannot find symbol"), "a compile error is not a download")
        for log in DOWNLOAD_LOGS:
            self.assertTrue(run.never_started(log), log)
        for log in NOT_DOWNLOAD_LOGS:
            self.assertFalse(run.never_started(log), log)

    def test_a_crashed_server_says_its_crash_and_is_not_out_of_memory(self):
        # a crash report lists the JVM's flags, and the gate's server runs with -XX:+ExitOnOutOfMemoryError: that flag
        # is not an OutOfMemoryError, and the crash is what the job must say
        crash = ("[Server thread/ERROR] [minecraft/GameTestServer]: Game test server crashed\n"
                 "---- Minecraft Crash Report ----\n// Ouch. That hurt :(\n\nTime: 2026-12-12 23:40:53\n"
                 "Description: Exception in server tick loop\n\n"
                 "java.lang.NullPointerException: Cannot invoke \"a.B.c()\" because \"size\" is null\n"
                 "\tat a.B.push(B.java:133)\n\n"
                 "\tJVM Flags: 4 total; -Xmx3g -XX:+ExitOnOutOfMemoryError -XX:+UnlockDiagnosticVMOptions\n"
                 "BUILD FAILED in 57s\n")
        log = g.parse_log(crash)
        self.assertFalse(log["oom"], "the ExitOnOutOfMemoryError flag is not running out of memory")
        p = run.check_attempt({"log": log, "record": None, "timedOut": False}, ["AGameTest"], ["AGameTest"])
        self.assertFalse(any("out of memory" in x for x in p))
        self.assertTrue(any("crashed" in x and "NullPointerException" in x and "server tick loop" in x for x in p), p)
        self.assertTrue(g.parse_log("Terminating due to java.lang.OutOfMemoryError: Java heap space")["oom"])
        self.assertTrue(g.parse_log("java.lang.OutOfMemoryError: Java heap space")["oom"])
        self.assertIsNone(g.parse_log(LOG_OK)["crash"])

    def test_no_result_line_no_record_or_no_test_is_a_problem(self):
        a = {"log": g.parse_log("BUILD SUCCESSFUL"), "record": None, "timedOut": True}
        p = run.check_attempt(a, ["AGameTest"], ["AGameTest"])
        self.assertTrue(any("never printed" in x for x in p))
        self.assertTrue(any("time limit" in x for x in p))
        self.assertTrue(any("no run record" in x for x in p))
        a = {"log": g.parse_log(LOG_OK), "record": rec([], registered=0), "timedOut": False}
        self.assertTrue(any("no test of ours" in x for x in run.check_attempt(a, [], [])))

    def test_the_classes_a_job_must_run(self):
        tier = {"AGameTest": {}, "BGameTest": {}, "CGameTest": {}}
        self.assertEqual(run.expected_classes(tier, ["AGameTest.t0", "CGameTest"], []), ["AGameTest", "CGameTest"])
        self.assertEqual(run.expected_classes(tier, [], ["agametest"]), ["BGameTest", "CGameTest"])


# fake Gradle logs (docs/GATE_B.md, "Downloads in CI"): failures before any server ran, for want of a download ...
DOWNLOAD_LOGS = [
    # the coverage map's red of 26 Nov: the Mojang asset download, 9 s into Gradle
    "> Task :downloadAssets FAILED\nBUILD FAILED in 9s\n* What went wrong:\n"
    "Execution failed for task ':downloadAssets' (registered in build file 'build.gradle').\n",
    "* What went wrong:\nCould not resolve net.neoforged:neoform:1.21.8.\n> Could not GET 'https://x/y.pom'.\n",
    "> Could not find a:b:1.\n  Searched in the following locations:\nnot found in any of the following sources:\n",
    "> Could not GET 'https://x/y.jar'. Received status code 503 from server: Service Unavailable\n",
    "Caused by: java.net.SocketTimeoutException: Read timed out\n",
    "> Could not HEAD 'https://x'.\n> Connection reset\n",
]
# ... and failures that are not downloads, or came after the server started: never retried
NOT_DOWNLOAD_LOGS = [
    "A.java:3: error: cannot find symbol\n> Task :compileJava FAILED\nBUILD FAILED\n",
    # a compile failure is not a download even beside a download-looking line (a warning, an offline repository)
    "Could not GET 'https://x' (offline)\n> Task :compileJava FAILED\n* What went wrong:\nCompilation failed\n",
    # the server ran: a GameTest failure (even one that read the network) is the retry rule's business
    "gt-adapter: 3 tests found\nConnection reset\n2 required tests failed :(\n",
    "1 required tests failed :(\nRead timed out\n",
    "> Task :test FAILED\nThere were failing tests.\n",
    "* What went wrong:\nExecution failed for task ':runGameTestServer'.\n> exit value 1\n",
    "BUILD SUCCESSFUL in 3m\n",
]


class DownloadRetry(unittest.TestCase):
    """attempt() with Gradle replaced: a download failure runs ONCE more, a minute later; nothing else is re-run."""

    def drive(self, logs):
        out = tempfile.mkdtemp()
        calls, sleeps = [], []

        def fake(name, out_dir, shard, classes, not_classes, exclude, timeout, extra):
            text = logs[min(len(calls), len(logs) - 1)]
            calls.append(name)
            g.write_text(os.path.join(out_dir, name + ".log"), text)
            return {"log": g.parse_log(text), "record": None, "timedOut": False, "seconds": 9.0,
                    "logFile": name + ".log"}

        old = run._attempt
        run._attempt = fake
        try:
            a = run.attempt("run", out, "ci", [], [], [], 1, [], sleep=sleeps.append)
            return a, calls, sleeps, sorted(os.listdir(out))
        finally:
            run._attempt = old
            shutil.rmtree(out)

    def test_a_download_failure_runs_once_more_after_a_minute_and_is_recorded(self):
        a, calls, sleeps, files = self.drive([DOWNLOAD_LOGS[0], LOG_OK])
        self.assertEqual(calls, ["run", "run"])
        self.assertEqual(sleeps, [run.DOWNLOAD_RETRY_SECONDS])
        self.assertEqual(run.DOWNLOAD_RETRY_SECONDS, 60)
        self.assertIn("downloadAssets", a["downloadRetry"]["why"])
        self.assertEqual(a["downloadRetry"]["firstLog"], "run-download-failed.log")
        self.assertEqual(files, ["run-download-failed.log", "run.log"], "the failed attempt's log is kept")

    def test_a_second_download_failure_is_not_run_a_third_time(self):
        a, calls, sleeps, _ = self.drive([DOWNLOAD_LOGS[1]])
        self.assertEqual(calls, ["run", "run"], "once more, never twice")
        self.assertEqual(len(sleeps), 1)
        self.assertIn("downloadRetry", a)

    def test_a_compile_test_or_gate_failure_is_never_retried(self):
        for log in NOT_DOWNLOAD_LOGS:
            a, calls, sleeps, _ = self.drive([log, LOG_OK])
            self.assertEqual((calls, sleeps), (["run"], []), log)
            self.assertNotIn("downloadRetry", a)

    def test_the_job_says_it_passed_on_a_download_retry(self):
        res = {"kind": "covmap", "label": "job-0-r0", "verdict": "green", "tests": [], "problems": [],
               "downloadRetries": [{"attempt": "run", "why": "> Task :downloadAssets FAILED"}]}
        self.assertIn("passed on a download retry", run.summary(res))
        res["verdict"] = "red"
        self.assertNotIn("passed on a download retry", run.summary(res))

    def test_a_test_that_left_a_live_wish_is_named_but_does_not_turn_the_gate_red(self):
        row = {"name": "OneEndingGameTest.oneEnding", "outcome": "passed", "required": True,
               "leakedLiveWish": True}
        res = {"kind": "ci", "label": "", "verdict": "green", "tests": [row], "problems": []}
        self.assertIn("leaked a live wish: OneEndingGameTest.oneEnding", run.summary(res))
        self.assertEqual(run.job_verdict(res), "green", "a warning, never a failure")
        row["leakedLiveWish"] = False
        self.assertNotIn("leaked a live wish", run.summary(res))


class FlakingNow(unittest.TestCase):
    """The list of flaking tests: what a green retry hides, for as long as it keeps happening."""

    def rec(self, day, outcome, name="AGameTest.t0", tree=None):
        return {"startedUtc": "2026-12-%02dT00:00:00Z" % day, "tree": tree or "t%d" % day, "kind": "pr",
                "tests": [{"name": name, "outcome": outcome, "seconds": 1, "error": "a | b" if outcome == "flaky" else None}]}

    def test_only_recent_flakes_are_listed_and_a_fixed_one_leaves(self):
        import calendar
        import time
        now = calendar.timegm(time.strptime("2026-12-20", "%Y-%m-%d"))
        recs = [self.rec(1, "flaky", "OldGameTest.t"), self.rec(17, "flaky"), self.rec(18, "flaky"), self.rec(19, "passed"),
                self.rec(19, "failed", "BGameTest.red")]
        rows = issues.flaking_now(recs, now)
        self.assertEqual([(r["test"], r["failures"], r["runs"]) for r in rows], [("AGameTest.t0", 2, 3)],
                         "an old flake has left, and a plain red is no flake")
        self.assertIn("| `AGameTest.t0` | 2 of 3 runs | 2026-12-18 | `a / b` |", issues.flakes_body(rows, 7))


class Retry(unittest.TestCase):
    """run_job with the server replaced: a failure is retried once, by itself, and flaky only if it then passes."""

    again, born = [], None

    def drive(self, first_failed, retry_passes, n_fail_names=None):
        names = n_fail_names or IDS
        calls = []

        def fake_attempt(name, out_dir, shard, classes, not_classes, exclude, timeout, extra):
            calls.append((name, list(classes)))
            if name.startswith("again"):
                ids = [i for i in names if g.short_name(i, ["AGameTest", "BGameTest"]).split(".")[0] in classes]
                n = int(name.split("-")[1]) - 1
                bad = [i for i in ids if i in self.again[n]]
                text = LOG_OK.replace("4 required", "%d required" % (len(ids) + 1)).replace("3 tests", "%d tests" % len(ids))
                return {"log": g.parse_log(text), "record": rec(ids, failed=bad), "timedOut": False, "seconds": 1.0,
                        "logFile": name + ".log"}
            if name == "run":
                return {"log": g.parse_log(LOG_OK.replace("4 required", "%d required" % (len(names) + 1))),
                        "record": rec(names, failed=first_failed), "timedOut": False, "seconds": 1.0,
                        "logFile": "run.log"}
            ids = [i for i in names if g.short_name(i, ["AGameTest", "BGameTest"]).lower() in
                   {c.lower() for c in classes}]
            return {"log": g.parse_log(LOG_OK), "record": rec(ids, failed=[i for i in ids if i not in retry_passes],
                                                              vanilla=False),
                    "timedOut": False, "seconds": 1.0, "logFile": name + ".log"}

        out = tempfile.mkdtemp()
        old_attempt, old_scan, old_tree, old_commit = run.attempt, g.scan_tier, g.gate_tree, run._commit
        run.attempt = fake_attempt
        g.scan_tier = lambda root=g.ROOT: {"AGameTest": {"ns": "moddingfromamod", "tests": 2},
                                           "BGameTest": {"ns": "moddingfromamod", "tests": 1}}
        g.gate_tree = lambda rev="HEAD", root=g.ROOT: "tree"
        run._commit = lambda: "abc"
        try:
            a = types.SimpleNamespace(shard="ci,default", classes=None, classes_file=None, not_classes=None, no_python=False,
                                      not_classes_file=None, exclude=None, flake_register=None, out=out, retry=True,
                                      timeout=1, kind="nightly", label="job-0", gradle_arg=None, plan=None, job=0,
                                      born_clean=self.born)
            code = run.run_job(a)
            return code, g.read_json(os.path.join(out, "job.json")), calls
        finally:
            run.attempt, g.scan_tier, g.gate_tree, run._commit = old_attempt, old_scan, old_tree, old_commit
            shutil.rmtree(out)

    def test_a_failure_that_passes_alone_is_flaky_and_the_job_is_green(self):
        code, res, calls = self.drive([IDS[0]], [IDS[0]])
        self.assertEqual(code, 0)
        self.assertEqual(calls[1], ("retry-0", ["AGameTest.t0"]), "the retry runs that one test and nothing else")
        row = next(r for r in res["tests"] if r["id"] == IDS[0])
        self.assertEqual(row["outcome"], "flaky")
        self.assertEqual(row["retry"], {"ran": True, "passed": True, "seconds": 1.0, "error": None, "alone": True})

    def own(self, first_failed, again_failed, own=("AGameTest",), registered=()):
        """The same job for a change that wrote or edited `own`; `again_failed`: what fails on each extra server."""
        d = tempfile.mkdtemp()
        g.write_json(os.path.join(d, "selection.json"), {"own": list(own)})
        g.write_json(os.path.join(d, "reg.json"), {"tests": [{"test": t} for t in registered]})
        old = run.REGISTER
        run.REGISTER = os.path.join(d, "reg.json")
        self.again, self.born = list(again_failed), os.path.join(d, "selection.json")
        try:
            return self.drive(first_failed, IDS)
        finally:
            run.REGISTER, self.again, self.born = old, [], None
            shutil.rmtree(d)

    def test_a_test_this_change_wrote_that_flakes_is_red_and_says_what_to_do(self):
        code, res, _ = self.own([IDS[0]], [[], []])
        self.assertEqual(code, 1)
        self.assertEqual([b["test"].lower() for b in res["bornFlaky"]], ["agametest.t0"])
        self.assertIn("FLAKY IN THIS CHANGE", run.summary(res))

    def test_somebody_elses_flake_never_blocks_a_change(self):
        code, res, _ = self.own([IDS[0]], [[], []], own=("BGameTest",))
        self.assertEqual((code, res["bornFlaky"]), (0, []))
        code, res, _ = self.own([IDS[0]], [[], []], registered=("AGameTest.t0",))
        self.assertEqual((code, res["bornFlaky"]), (0, []), "a registered flake in an edited class has its issue")

    def test_a_class_this_change_wrote_runs_twice_more_and_a_failure_there_is_red(self):
        code, res, calls = self.own([], [[], [IDS[0]]])
        self.assertEqual([c for c in calls if c[0].startswith("again")],
                         [("again-1", ["AGameTest"]), ("again-2", ["AGameTest"])])
        self.assertEqual(code, 1)
        self.assertEqual(res["bornFlaky"][0]["where"], "again-2")
        self.assertEqual(next(r for r in res["tests"] if r["id"] == IDS[0])["outcome"], "flaky", "the history sees it")
        code, res, _ = self.own([], [[], []])
        self.assertEqual((code, res["bornFlaky"]), (0, []))

    def test_a_change_to_no_test_runs_nothing_more(self):
        _, _, calls = self.own([], [[], []], own=())
        self.assertEqual([c[0] for c in calls], ["run"])

    def test_a_failure_that_fails_alone_too_is_red(self):
        code, res, _ = self.drive([IDS[0]], [])
        self.assertEqual(code, 1)
        self.assertEqual(res["verdict"], "red")
        self.assertEqual(next(r for r in res["tests"] if r["id"] == IDS[0])["outcome"], "failed")

    def test_each_failure_is_retried_alone_until_there_are_too_many(self):
        _, _, calls = self.drive(IDS[:2], [])
        self.assertEqual([c[1] for c in calls[1:]], [["AGameTest.t0"], ["AGameTest.t1"]])
        many = ["moddingfromamod:agametest.t%d" % i for i in range(run.MAX_ALONE + 1)]
        _, res, calls = self.drive(many, many, many)
        self.assertEqual(len(calls), 2, "past MAX_ALONE failures, one server retries them together")
        self.assertTrue(all(r["outcome"] == "flaky" and r["retry"]["alone"] is False for r in res["tests"]))


PLAN = {"shard": "ci,default", "tierClasses": {"AGameTest": 2, "BGameTest": 1}, "tierTests": 3,
        "jobs": [{"index": 0, "classes": [], "notClasses": ["BGameTest"]},
                 {"index": 1, "classes": ["BGameTest"], "notClasses": []}]}


def job(label, rows, problems=(), exclude=()):
    return {"label": label, "commit": "c1", "tree": "t1", "startedUtc": "2026-11-25T09:23:00Z", "wallSeconds": 60,
            "registered": len(rows), "executed": len(rows), "result": "x", "problems": list(problems),
            "filter": {"exclude": list(exclude)},
            "tests": [{"name": g.short_name(i, ["AGameTest", "BGameTest"]), "id": i, "required": True,
                       "outcome": o, "seconds": 1.0, "batch": "b"} for i, o in rows]}


class Merge(unittest.TestCase):
    def jobs(self, a_rows=None, b_rows=None):
        a_rows = a_rows if a_rows is not None else [(IDS[0], "passed"), (IDS[1], "passed")]
        b_rows = b_rows if b_rows is not None else [(IDS[2], "passed")]
        return [job("job-0", a_rows), job("job-1", b_rows)]

    def test_a_complete_green_run_is_full_tier_evidence(self):
        r = nightly.merge(PLAN, self.jobs(), {}, "nightly")
        self.assertEqual((r["verdict"], r["fullTier"], r["problems"]), ("green", True, []))
        self.assertEqual(r["counts"]["total"], 3)

    def test_a_flake_reads_green_and_is_counted(self):
        r = nightly.merge(PLAN, self.jobs([(IDS[0], "flaky"), (IDS[1], "passed")]), {}, "nightly")
        self.assertEqual((r["verdict"], r["counts"]["flaky"]), ("green", 1))

    def test_a_missing_job_a_short_class_or_a_test_run_twice_is_red(self):
        r = nightly.merge(PLAN, [self.jobs()[0], None], {}, "nightly")
        self.assertEqual(r["verdict"], "red")
        self.assertFalse(r["fullTier"])
        self.assertTrue(any("job 1 left no result" in p for p in r["problems"]))
        r = nightly.merge(PLAN, self.jobs([(IDS[0], "passed")]), {}, "nightly")
        self.assertTrue(any("AGameTest: its source declares 2" in p for p in r["problems"]), r["problems"])
        r = nightly.merge(PLAN, self.jobs(None, [(IDS[2], "passed"), (IDS[0], "passed")]), {}, "nightly")
        self.assertTrue(any("ran in job 0 and in job 1" in p for p in r["problems"]))

    def test_a_job_problem_is_the_runs_problem(self):
        js = self.jobs()
        js[1]["problems"] = ["the server registered 2 tests and ran 1"]
        self.assertEqual(nightly.merge(PLAN, js, {}, "nightly")["verdict"], "red")

    def test_a_failure_is_red_unless_the_register_knows_the_test(self):
        js = self.jobs([(IDS[0], "failed"), (IDS[1], "passed")])
        self.assertEqual(nightly.merge(PLAN, js, {}, "nightly")["verdict"], "red")
        reg = {"agametest.t0": {"test": "AGameTest.t0", "issue": "#1"}}
        r = nightly.merge(PLAN, self.jobs([(IDS[0], "failed"), (IDS[1], "passed")]), reg, "nightly")
        self.assertEqual((r["verdict"], r["counts"]["known-flaky"]), ("green", 1))

    def test_a_run_that_left_out_a_test_not_in_the_register_is_not_full_tier(self):
        js = [job("job-0", [(IDS[1], "passed")], exclude=["AGameTest.t0"]), job("job-1", [(IDS[2], "passed")])]
        r = nightly.merge(PLAN, js, {}, "release")
        self.assertFalse(r["fullTier"])
        reg = {"agametest.t0": {"test": "AGameTest.t0", "issue": "#1"}}
        r = nightly.merge(PLAN, [job("job-0", [(IDS[1], "passed")], exclude=["AGameTest.t0"]),
                                 job("job-1", [(IDS[2], "passed")])], reg, "release")
        self.assertEqual((r["verdict"], r["fullTier"]), ("green", True), r["problems"])

    def test_the_merge_finds_each_jobs_result_however_deep_its_artifact_put_it(self):
        d = tempfile.mkdtemp()
        try:
            deep = os.path.join(d, "gate-job-0", "gate-job", "job.json")
            g.write_json(deep, job("job-0", [(IDS[0], "passed")]))
            g.write_json(os.path.join(d, "gate-job-1", "job.json"), job("job-1", [(IDS[2], "passed")]))
            self.assertEqual(g.job_files([d]), sorted([deep, os.path.join(d, "gate-job-1", "job.json")]))
            self.assertEqual(g.job_files([deep]), [deep], "a job.json named directly is taken as it is")
            self.assertEqual(g.job_files([os.path.join(d, "nothing-here")]), [])
        finally:
            shutil.rmtree(d)

    def test_a_lone_artifact_unpacked_straight_into_the_download_folder_is_found(self):
        # download-artifact unpacks a pattern's only match into the path itself, not into a folder of its name
        # (covmap-red, 2026-12-18: the one-job night that said "no analysis")
        d = tempfile.mkdtemp()
        try:
            g.write_json(os.path.join(d, "job.json"), job("job-0", [(IDS[0], "passed")]))
            self.assertEqual(g.job_files([d]), [os.path.join(d, "job.json")])
        finally:
            shutil.rmtree(d)

    def test_the_merge_of_the_whole_download_folder_sees_every_job(self):
        d = tempfile.mkdtemp()
        try:
            jobs = os.path.join(d, "jobs")
            g.write_json(os.path.join(jobs, "gate-job-0", "job.json"),
                         job("job-0", [(IDS[0], "passed"), (IDS[1], "passed")]))
            g.write_json(os.path.join(jobs, "gate-job-1", "job.json"), job("job-1", [(IDS[2], "passed")]))
            g.write_json(os.path.join(d, "plan.json"), PLAN)
            a = types.SimpleNamespace(plan=os.path.join(d, "plan.json"), register="", kind="nightly", run_url="",
                                      out=os.path.join(d, "rec.json"), report=None, jobs=[jobs])
            nightly.merge_cmd(a)
            rec = g.read_json(os.path.join(d, "rec.json"))
            self.assertNotIn("job 1", " ".join(rec["problems"]), rec["problems"])
            self.assertEqual(rec["verdict"], "green", rec["problems"])
        finally:
            shutil.rmtree(d)

    def test_each_workflow_merges_the_download_folder_not_a_glob_of_artifact_names(self):
        wf = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".github", "workflows")
        for name, prefix in (("covmap.yml", "covmap-job-"), ("nightly.yml", "gate-job-")):
            with open(os.path.join(wf, name), encoding="utf-8") as f:
                text = f.read()
            self.assertIn("pattern: %s*" % prefix, text, name)
            self.assertNotIn("jobs/%s*" % prefix, text,
                             "%s globs the artifact folders, which a lone artifact does not have" % name)

    def test_the_report_names_what_failed(self):
        r = nightly.merge(PLAN, self.jobs([(IDS[0], "failed"), (IDS[1], "passed")]), {}, "nightly")
        self.assertIn("`AGameTest.t0`", nightly.report(r))


def stored(tree, outcome, started, kind="nightly", verdict="green", name="AGameTest.t0", full=True):
    return {"kind": kind, "tree": tree, "commit": "c-" + tree, "startedUtc": started, "verdict": verdict,
            "fullTier": full, "tests": [{"name": name, "id": "moddingfromamod:" + name.lower(), "outcome": outcome,
                                         "seconds": 2.0, "batch": "b"}]}


class History(unittest.TestCase):
    def test_a_test_that_passed_and_failed_at_one_tree_is_flaky_and_across_trees_is_not(self):
        runs = [stored("t1", "passed", "1"), stored("t2", "failed", "2")]
        self.assertEqual(history.flaky(runs), {}, "a fail after a code change is a regression, not a flake")
        runs.append(stored("t2", "passed", "3"))
        self.assertEqual(sorted(history.flaky(runs)), ["AGameTest.t0"])
        self.assertEqual(history.flaky(runs)["AGameTest.t0"]["trees"], ["t2"])
        self.assertIn("AGameTest.t0", history.flaky([stored("t9", "flaky", "1")]), "failed then passed alone")

    def test_a_renamed_test_keeps_its_history(self):
        ren = {"oldgametest": "NewGameTest", "newgametest.a": "NewGameTest.b"}
        self.assertEqual(history.rename("OldGameTest.x", ren), "NewGameTest.x")
        self.assertEqual(history.rename("OldGameTest.a", ren), "NewGameTest.b", "renames chain")
        self.assertEqual(history.rename("Other.a", ren), "Other.a")

    def test_the_last_green_full_run(self):
        runs = [stored("t1", "passed", "1"), stored("t2", "failed", "2", verdict="red"),
                stored("t3", "passed", "3", kind="pr"), stored("t4", "passed", "4", full=False)]
        self.assertEqual(history.last_green_full(runs, ("nightly",))["tree"], "t1")

    def test_records_store_one_file_each_and_read_back(self):
        d = tempfile.mkdtemp()
        try:
            r = dict(stored("t1", "passed", "2026-11-25T09:23:41.5Z"), commit="0123456789abcdef")
            rel = history.store(d, r)
            self.assertEqual(rel, "runs/2026-11/20261125T092341-nightly-0123456789.json.gz")
            self.assertEqual(history.store(d, r), rel, "the same record, the same file")
            self.assertEqual(len(history.load_records(d)), 1)
            self.assertTrue(os.path.exists(os.path.join(d, "README.md")))
        finally:
            shutil.rmtree(d)

    def test_a_pull_requests_run_is_recorded_as_one_and_is_never_full_tier_evidence(self):
        j = job("pr-7", [(IDS[0], "flaky")])
        rec = history.pr_record(j, {"id": 99, "html_url": "u", "pull_requests": [{"number": 7}]})
        self.assertEqual((rec["kind"], rec["label"], rec["fullTier"], rec["runUrl"]), ("pr", "pr7", False, "u"))
        self.assertIn("AGameTest.t0", history.flaky([dict(rec, tree="t1")]), "its flakes count")

    def test_the_report_names_flakes_not_in_the_register(self):
        runs = [stored("t2", "failed", "2"), stored("t2", "passed", "3")]
        self.assertIn("NOT IN THE REGISTER", history.report(runs, register={}))
        self.assertIn("register: #7", history.report(runs, register={"agametest.t0": {"issue": "#7"}}))


class TheRegister(unittest.TestCase):
    def test_the_committed_register_is_well_formed_and_every_row_names_its_issue(self):
        reg = g.read_json(history.REGISTER)
        tier = g.scan_tier()
        for row in reg["tests"]:
            self.assertRegex(row["test"], r"^\w+\.\w+$")
            self.assertIn(row["test"].split(".")[0], tier, "a register row names a GameTest class that exists")
            self.assertRegex(row.get("issue", ""), r"^#\d+$", "a row names its issue in this repository")
            self.assertTrue(row.get("seen"), "a row says where it was seen to pass and fail at one commit")

    def test_the_committed_renames_are_well_formed(self):
        for old, new in g.read_json(history.RENAMES)["renames"].items():
            self.assertRegex(old, r"^\w+(\.\w+)?$")
            self.assertRegex(new, r"^\w+(\.\w+)?$")


class Issue(unittest.TestCase):
    def test_one_issue_opens_on_red_updates_while_red_and_closes_on_green(self):
        self.assertEqual(issues.plan_action("red", []), "open")
        self.assertEqual(issues.plan_action("red", [5]), "update")
        self.assertEqual(issues.plan_action("green", [5]), "close")
        self.assertEqual(issues.plan_action("green", []), "nothing")


class ThisTree(unittest.TestCase):
    def test_the_real_tier_scans_and_plans(self):
        p = nightly.plan("ci,default", 4)
        self.assertGreater(p["tierTests"], 1000)
        self.assertIn("McpGameTest", p["tierClasses"])
        planned = [c for j in p["jobs"] for c in j["planned"]]
        self.assertEqual(sorted(planned), sorted(p["tierClasses"]))


# a tiny world: two production files, three GameTest classes, and a map of which test ran what
J = "src/main/java/"
TIER3 = {"AGameTest": {"ns": "moddingfromamod_ci", "tests": 2, "path": J + "x/AGameTest.java"},
         "BGameTest": {"ns": "moddingfromamod", "tests": 3, "path": J + "x/BGameTest.java"},
         "CGameTest": {"ns": "moddingfromamod", "tests": 4, "path": J + "x/CGameTest.java"},
         "DGameTest": {"ns": "moddingfromamod", "tests": 5, "path": J + "y/DGameTest.java"}}
SOURCES = {J + "x/Foo.java": "class Foo { static final int K = 1; void a() {} void b() {} }",
           J + "x/Bar.java": "class Bar { int k = Foo.K; void c() {} } // Baz in a comment",
           J + "x/Baz.java": "class Baz { void tick() {} }",
           J + "x/AGameTest.java": "class AGameTest {}", J + "x/BGameTest.java": "class BGameTest { Bar b; }",
           J + "x/CGameTest.java": "class CGameTest {}", J + "y/DGameTest.java": "class DGameTest {}"}
TABLE = {"x/Foo#<clinit>": {"file": "x/Foo.java", "lines": [[3, 3]]}, "x/Foo#a": {"file": "x/Foo.java", "lines": [[10, 20]]}, "x/Foo#b": {"file": "x/Foo.java", "lines": [[30, 40]]},
         "x/Bar#c": {"file": "x/Bar.java", "lines": [[5, 9]]}, "x/Baz#tick": {"file": "x/Baz.java", "lines": [[3, 4]]}}
BLOBS = {"x/Foo.java": "f1", "x/Bar.java": "b1", "x/Baz.java": "z1"}


def a_map(built="2026-11-25T00:00:00Z"):
    analysis = {"methods": TABLE, "units": {"__boot__": ["x/Foo#<clinit>"], "__idle__": ["x/Baz#tick"], "AGameTest": ["x/Foo#a"],
                                             "CGameTest": ["x/Foo#b", "x/Baz#tick"], "BGameTest": ["x/Bar#c"]}}
    m = covmap.build([analysis], "c1", "t1", BLOBS, "full")
    m["built"] = built
    return m


NOW = 1795600000.0   # 2026-11-25


def pick(changes, cmap="default", blobs=None):
    cm = a_map() if cmap == "default" else cmap
    return selection.Selector(TIER3, SOURCES, cm, blobs if blobs is not None else BLOBS, now=NOW).select(changes)


class Selection(unittest.TestCase):
    def test_a_change_inside_a_method_selects_the_tests_that_ran_it_and_ci(self):
        s = pick([selection.Change("M", J + "x/Foo.java", J + "x/Foo.java", [(32, 33)])])
        self.assertEqual(s["mode"], "targeted")
        self.assertEqual(sorted(s["classes"]), ["AGameTest", "CGameTest", "DGameTest"])
        self.assertIn("runs Foo#b", s["classes"]["CGameTest"])
        self.assertEqual(s["classes"]["AGameTest"], ["the ci shard"], "only as ci: it never ran Foo#b")
        self.assertEqual(s["classes"]["DGameTest"], ["the map has not placed it"])

    def test_the_test_classes_a_change_wrote_or_edited_are_its_own_and_the_rest_are_not(self):
        path = TIER3["CGameTest"]["path"]
        for c in (selection.Change("A", None, path), selection.Change("M", path, path, [(1, 1)])):
            self.assertEqual(pick([c])["own"], ["CGameTest"])
        self.assertEqual(pick([selection.Change("M", J + "x/Foo.java", J + "x/Foo.java", [(32, 33)])])["own"], [],
                         "a test that only runs the changed code is not the change's own")

    def test_a_flake_the_last_run_found_stays_this_changes_own(self):
        self.assertEqual(selection.born_flaky_classes({"bornFlaky": [{"test": "CGameTest.t0"}, {"test": "CGameTest.t1"}]}),
                         ["CGameTest"])
        self.assertEqual(selection.born_flaky_classes(None), [])

    def test_a_change_outside_every_method_is_the_whole_file(self):
        s = pick([selection.Change("M", J + "x/Foo.java", J + "x/Foo.java", [(1, 2)], ["import x.Y;"])])
        self.assertIn("reaches Foo (a change outside its methods)", s["classes"]["CGameTest"])
        self.assertNotIn("BGameTest", s["classes"], "an import is not a constant: Foo's users are not reached")

    def test_a_changed_constant_reaches_every_file_that_names_its_class(self):
        s = pick([selection.Change("M", J + "x/Foo.java", J + "x/Foo.java", [(1, 1)],
                                   ["    static final int K = 1;", "    static final int K = 2;"])])
        self.assertIn("reaches Bar, which names Foo (a constant changed)", s["classes"]["BGameTest"],
                      "a copied constant reaches its users, which never execute Foo")

    def test_a_file_changed_since_the_map_is_the_whole_file_without_the_maps_commit(self):
        s = pick([selection.Change("M", J + "x/Foo.java", J + "x/Foo.java", [(32, 33)])],
                 blobs=dict(BLOBS, **{"x/Foo.java": "f2"}))
        self.assertTrue(any("since the map" in w for w in s["classes"]["AGameTest"]))

    def test_with_the_maps_commit_a_hunk_is_carried_back_through_the_drift(self):
        # since the map, 5 lines were inserted at the top of Foo: line 37 now is line 32 then, inside Foo#b
        drift = lambda path: [(1, 0, 2, 5)]  # noqa: E731
        s = selection.Selector(TIER3, SOURCES, a_map(), dict(BLOBS, **{"x/Foo.java": "f2"}), now=NOW,
                               drift=drift).select([selection.Change("M", J + "x/Foo.java", J + "x/Foo.java", [(37, 38)])])
        self.assertIn("runs Foo#b", s["classes"]["CGameTest"])
        self.assertEqual(s["classes"]["AGameTest"], ["the ci shard"], "not the whole file: Foo#a is not reached")

    def test_drift_maps_lines_moved_and_changed(self):
        drift = [(10, 2, 10, 5), (30, 0, 33, 4)]   # 2 lines became 5 at 10; 4 lines inserted after 29
        self.assertEqual(selection.to_map_lines(5, 5, drift), (5, 5), "above every hunk: unmoved")
        self.assertEqual(selection.to_map_lines(12, 12, drift), (10, 11), "inside a changed hunk: its whole old range")
        self.assertEqual(selection.to_map_lines(20, 20, drift), (17, 17), "below it: moved by its growth")
        self.assertEqual(selection.to_map_lines(34, 34, drift), (30, 31), "an inserted line: the lines it sits between")
        self.assertEqual(selection.to_map_lines(40, 40, drift), (33, 33))

    def test_a_version_bump_selects_nothing_but_another_property_is_the_tier(self):
        bump = selection.Change("M", "gradle.properties", "gradle.properties", [(15, 15)],
                                ["mod_version=1.0.10", "mod_version=1.0.11"])
        self.assertEqual(pick([bump])["mode"], "targeted")
        other = selection.Change("M", "gradle.properties", "gradle.properties", [(3, 3)], ["neo_version=1", "neo_version=2"])
        self.assertEqual(pick([other])["mode"], "tier")

    def test_code_that_runs_with_no_test_running_is_the_whole_tier(self):
        s = pick([selection.Change("M", J + "x/Baz.java", J + "x/Baz.java", [(3, 3)])])
        self.assertEqual(s["mode"], "tier")
        self.assertTrue(any("no test running" in w for w in s["why"]))

    def test_tests_that_name_a_changed_class_run_and_a_comment_is_not_a_name(self):
        s = pick([selection.Change("A", None, J + "x/Bar2.java")])
        self.assertNotIn("BGameTest", [c for c, w in s["classes"].items() if "names Bar2" in w])
        s = pick([selection.Change("M", J + "x/Bar.java", J + "x/Bar.java", [(6, 6)])])
        self.assertIn("names Bar", s["classes"]["BGameTest"])
        s = pick([selection.Change("M", J + "x/Baz.java", J + "x/Baz.java", [])], cmap=None)
        self.assertNotIn("names Baz", s["classes"].get("BGameTest", []), "Bar names Baz only in a comment")

    def test_a_static_initialiser_run_at_start_up_reaches_its_file_and_what_names_its_class(self):
        s = pick([selection.Change("M", J + "x/Foo.java", J + "x/Foo.java", [(3, 3)], ["static int[] T = {1};"])])
        self.assertEqual(s["mode"], "targeted", "not the whole tier")
        self.assertIn("reaches Foo (its static initialiser changed)", s["classes"]["CGameTest"])
        self.assertIn("reaches Bar, which names Foo (a static initialiser changed)", s["classes"]["BGameTest"])

    def test_a_tests_own_helper_is_code_the_map_sees_and_the_runner_is_the_harness(self):
        helper = J + "com/moddingfromamod/testing/TestPlots.java"
        self.assertEqual(pick([selection.Change("M", helper, helper, [(1, 1)])])["mode"], "targeted")
        for p in [J + "com/moddingfromamod/testing/gt/TestHygiene.java", J + "com/moddingfromamod/testing/GateShards.java",
                  J + "com/moddingfromamod/testing/mixin/GameTestBatchOrderMixin.java"]:
            self.assertEqual(pick([selection.Change("M", p, p, [(1, 1)])])["mode"], "tier", p)

    def test_what_the_map_cannot_see_is_the_whole_tier(self):
        for p in ["build.gradle", "src/main/resources/data/moddingfromamod/x.json", "gradle.properties",
                  J + "com/moddingfromamod/mixin/FooMixin.java", J + "com/moddingfromamod/testing/gt/GameTestAdapter.java",
                  "tools/cbscript.zip", "somewhere/new.txt"]:
            self.assertEqual(pick([selection.Change("M", p, p)])["mode"], "tier", p)

    def test_docs_tools_and_unit_tests_select_only_ci_and_the_unplaced(self):
        for p in ["docs/GATE_B.md", "README.md", ".github/workflows/ci.yml", "tools/gate/gate.py",
                  "src/test/java/x/FooTest.java", "corpus/gate-flakes.json", "gate-a.gradle", "art/icon.png"]:
            s = pick([selection.Change("M", p, p)])
            self.assertEqual((s["mode"], sorted(s["classes"])), ("targeted", ["AGameTest", "DGameTest"]), p)

    def test_no_map_or_an_old_map_is_the_whole_tier(self):
        c = [selection.Change("M", J + "x/Foo.java", J + "x/Foo.java", [(32, 33)])]
        self.assertEqual(pick(c, cmap=None)["mode"], "tier")
        self.assertEqual(pick(c, cmap=a_map(built="2026-10-01T00:00:00Z"))["mode"], "tier")

    def test_a_changed_gametest_runs_itself_and_a_new_file_reaches_its_package(self):
        s = pick([selection.Change("M", J + "x/CGameTest.java", J + "x/CGameTest.java", [])])
        self.assertIn("its own file changed", s["classes"]["CGameTest"])
        s = pick([selection.Change("A", None, J + "x/Qux.java")])
        self.assertEqual((s["mode"], sorted(s["classes"])), ("targeted", ["AGameTest", "DGameTest"]),
                         "a new class is reached through the changed code that names it, not its whole package")
        found = selection.Selector(TIER3, dict(SOURCES, **{J + "x/Hook.java": "@EventBusSubscriber class Hook {}"}),
                                   a_map(), BLOBS, now=NOW).select([selection.Change("A", None, J + "x/Hook.java")])
        self.assertEqual(found["mode"], "tier", "a class the game finds by itself")
        client = selection.Selector(TIER3, dict(SOURCES, **{J + "x/Cl.java": "@EventBusSubscriber(value = Dist.CLIENT) class Cl {}"}),
                                    a_map(), BLOBS, now=NOW).select([selection.Change("A", None, J + "x/Cl.java")])
        self.assertEqual(client["mode"], "targeted", "a GameTest server never loads a client-only subscriber")

    def test_a_client_asset_is_read_only_by_a_source_that_names_it(self):
        p = "src/main/resources/assets/moddingfromamod/items/wish_egg.json"
        self.assertEqual(pick([selection.Change("M", p, p)])["mode"], "targeted")
        self.assertEqual(pick([selection.Change("M", "src/main/resources/lessons/creature.md",
                                                "src/main/resources/lessons/creature.md")])["mode"], "tier")

    def test_the_selection_is_deterministic(self):
        c = [selection.Change("M", J + "x/Foo.java", J + "x/Foo.java", [(1, 2), (32, 33)])]
        self.assertEqual(pick(c), pick(list(c)))

    def test_hunks_read_from_a_zero_context_diff(self):
        d = "@@ -10,3 +10,4 @@\n@@ -40,0 +44,2 @@\n@@ -50 +55 @@\n"
        self.assertEqual(selection.parse_hunks(d), [(10, 12), (40, 41), (50, 50)])


class CoverageMap(unittest.TestCase):
    def test_ambient_methods_leave_every_unit_and_a_round_trip_keeps_the_sets(self):
        d = covmap.decode(a_map())
        self.assertEqual(d["units"]["CGameTest"], {"x/Foo#b"}, "Baz#tick ran with no test running")
        self.assertEqual(d["ambient"], {"x/Baz#tick", "x/Foo#<clinit>"})
        self.assertEqual(d["where"]["x/Foo#a"], ("x/Foo.java", [(10, 20)]))

    def test_a_partial_map_keeps_what_it_did_not_remap(self):
        prev = a_map()
        part = covmap.build([{"methods": TABLE, "units": {"BGameTest": ["x/Foo#a"]}}], "c2", "t2", BLOBS, "partial",
                            prev, ["BGameTest"])
        d = covmap.decode(part)
        self.assertEqual(d["units"]["BGameTest"], {"x/Foo#a"})
        self.assertEqual(d["units"]["CGameTest"], {"x/Foo#b"})
        self.assertEqual(part["units"]["CGameTest"]["commit"], "c1", "a kept unit says when it was mapped")

    def test_a_dropped_class_is_reported_and_one_that_left_the_tier_is_not(self):
        prev, cur = a_map(), a_map()
        del cur["units"]["BGameTest"]
        self.assertEqual(covmap.dropped(prev, cur, TIER3), ["BGameTest"])
        self.assertEqual(covmap.dropped(prev, cur, {"AGameTest": {}}), [])
        self.assertEqual(covmap.unplaced(cur, TIER3), ["BGameTest", "DGameTest"])

    def test_the_sweep_between_classes_is_ambient_never_a_class_s(self):
        # testing/gt/CoverageMap dumps the harness's sweep (and the leave handlers it fires) as __sweep__
        m = covmap.decode(covmap.build([{"methods": TABLE, "units": {
            "__sweep__": ["x/Bar#c"], "AGameTest": ["x/Foo#a", "x/Bar#c"], "BGameTest": ["x/Bar#c"]}}],
            "c1", "t1", BLOBS, "full"))
        self.assertIn("x/Bar#c", m["ambient"])
        self.assertEqual(m["units"]["AGameTest"], {"x/Foo#a"})
        self.assertNotIn("__sweep__", m["units"])

    def test_two_maps_of_one_commit_must_agree_but_for_the_listed_classes(self):
        a, b = a_map(), a_map()
        self.assertEqual(covmap.compare(a, b), [])
        other = covmap.build([{"methods": TABLE, "units": {"AGameTest": ["x/Foo#a", "x/Bar#c"],
                                                             "CGameTest": ["x/Foo#b"], "BGameTest": ["x/Bar#c"],
                                                             "__idle__": ["x/Baz#tick"]}}], "c1", "t1", BLOBS, "full")
        self.assertEqual(covmap.compare(a, other), [], "one method is timer noise")
        many = {"x/M%d#m" % i: {"file": "x/M%d.java" % i, "lines": [[1, 2]]} for i in range(8)}
        wide = covmap.build([{"methods": dict(TABLE, **many), "units": {
            "AGameTest": ["x/Foo#a"] + sorted(many), "CGameTest": ["x/Foo#b"], "BGameTest": ["x/Bar#c"],
            "__idle__": ["x/Baz#tick"]}}], "c1", "t1", BLOBS, "full")
        notes = []
        self.assertTrue(covmap.compare(a, wide, notes=notes), "eight more methods of nine, and the maps agree on "
                        "too little overall: a problem")
        self.assertEqual(covmap.compare(a, wide, ["AGameTest"]), [], "unless the class is listed")
        self.assertLess(covmap.noise(a, wide)["agree"], 1.0)

    def test_spread_noise_is_named_but_a_broken_mapping_run_fails(self):
        # 100 classes of 100 methods; one class gains 8 (over its own allowance): within the run's, named in notes
        methods = {"x/M%d#m" % i: {"file": "x/M.java", "lines": [[i, i]]} for i in range(10000)}
        def units(extra):
            u = {"C%d" % c: ["x/M%d#m" % (c * 100 + i) for i in range(100)] for c in range(100)}
            for c, ms in extra.items():
                u[c] = u[c][:max(0, len(u[c]) - ms)]
            return u
        a = covmap.build([{"methods": methods, "units": units({})}], "c", "t", {}, "full")
        one = covmap.build([{"methods": methods, "units": units({"C1": 8})}], "c", "t", {}, "full")
        notes = []
        self.assertEqual(covmap.compare(a, one, notes=notes), [])
        self.assertEqual(len(notes), 1)
        self.assertTrue(notes[0].startswith("C1:"))
        broken = covmap.build([{"methods": methods, "units": units({"C%d" % c: 8 for c in range(40)})}], "c", "t", {},
                              "full")
        self.assertTrue(covmap.compare(a, broken), "forty classes over: the mapping process is broken")

    def test_costs_keep_the_last_samples_and_their_rounded_median(self):
        c = None
        for s in (10.4, 30.0, 20.2, 99.0, 21.0, 22.0):
            c = covmap.costs_update(c, {"AGameTest": s})
        self.assertEqual(c["classes"]["AGameTest"]["samples"], [30.0, 20.2, 99.0, 21.0, 22.0])
        self.assertEqual(c["classes"]["AGameTest"]["median"], 22)

    def test_a_partial_run_maps_the_unplaced_and_the_changed(self):
        prev = a_map()
        blobs = dict(BLOBS, **{"x/CGameTest.java": "new"})
        prev["files"] = dict(BLOBS, **{"x/CGameTest.java": "old", "x/AGameTest.java": "a", "x/BGameTest.java": "b"})
        blobs.update({"x/AGameTest.java": "a", "x/BGameTest.java": "b"})
        self.assertEqual(covmap.to_remap("partial", prev, TIER3, blobs), ["CGameTest", "DGameTest"])
        self.assertEqual(covmap.to_remap("full", prev, TIER3, blobs), sorted(TIER3))


def full(tree, verdict="green", kind="nightly", fulltier=True, shard="ci,default", excluded=()):
    return {"kind": kind, "tree": tree, "commit": "c-" + tree, "verdict": verdict, "fullTier": fulltier,
            "shard": shard, "excluded": list(excluded), "runUrl": "u"}


class ReleaseEvidence(unittest.TestCase):
    REG = {"agametest.t0": {"test": "AGameTest.t0", "issue": "#1"}}

    def test_only_a_green_full_tier_run_of_the_same_code_is_evidence(self):
        self.assertIsNone(release.is_evidence(full("T"), "T", {}))
        self.assertIsNone(release.is_evidence(full("T", kind="release"), "T", {}))
        for rec, why in [(full("U"), "other code"), (full("T", verdict="red"), "red"),
                         (full("T", kind="pr"), "not a full-tier"), (full("T", shard="ci"), "shard"),
                         (full("T", fulltier=False), "whole tier"), (full("T", kind="covmap"), "not a full-tier")]:
            self.assertIn(why, release.is_evidence(rec, "T", {}) or "", rec)

    def test_a_record_names_its_code_by_todays_definition_of_the_tree(self):
        # written when the tree still counted .port/: recomputed from its commit, it covers the same code today
        old = full("OLD")
        self.assertIsNotNone(release.is_evidence(old, "T", {}))
        self.assertIsNone(release.is_evidence(old, "T", {}, tree_of=lambda r: "T"))

    def test_a_run_may_leave_out_only_the_registers_tests(self):
        self.assertIsNone(release.is_evidence(full("T", excluded=["AGameTest.t0"]), "T", self.REG))
        self.assertIn("not on the flake register",
                      release.is_evidence(full("T", excluded=["BGameTest.t0"]), "T", self.REG))

    def drive(self, before, after, run):
        calls = {"dispatch": 0}
        recs = [before, after]
        old_tree = g.gate_tree
        g.gate_tree = lambda rev="HEAD", root=g.ROOT: "T"
        clock = [1000.0]
        try:
            code = release.gate("o/r", "HEAD", "neoforge-1.21.8", "/nowhere", 60,
                                dispatch=lambda: calls.__setitem__("dispatch", calls["dispatch"] + 1),
                                latest_run=lambda since: run, refetch=lambda: recs.pop(0) if recs else [],
                                sleep=lambda s: clock.__setitem__(0, clock[0] + s), now=lambda: clock[0])
        finally:
            g.gate_tree = old_tree
        return code, calls["dispatch"]

    def test_a_covering_run_releases_without_running_the_tier(self):
        self.assertEqual(self.drive([full("T")], [], None), (0, 0))

    def test_no_covering_run_runs_the_tier_and_releases_only_if_it_is_green(self):
        done = {"status": "completed", "conclusion": "success", "html_url": "u"}
        self.assertEqual(self.drive([full("U")], [full("T", kind="release")], done), (0, 1))
        red = {"status": "completed", "conclusion": "failure", "html_url": "u"}
        self.assertEqual(self.drive([], [full("T", kind="release", verdict="red")], red), (1, 1))

    def test_a_targeted_or_ci_run_never_stands_in_for_the_tier(self):
        done = {"status": "completed", "conclusion": "success", "html_url": "u"}
        self.assertEqual(self.drive([full("T", kind="pr"), full("T", shard="ci")], [], done), (1, 1))

    def test_a_tier_that_does_not_finish_in_time_refuses(self):
        self.assertEqual(self.drive([], [], {"status": "in_progress", "html_url": "u"}), (1, 1))


class PublishRace(unittest.TestCase):
    """Two workflows record to gate-data seconds apart (Nightly's merge, the platform smoke's record): the one whose
    push loses the race must rebase over the other's commit and push again, never drop its record."""

    def test_the_second_writer_rebases_and_both_records_land(self):
        import shutil
        import subprocess
        import tempfile
        root = tempfile.mkdtemp()
        try:
            def git(cwd, *a):
                subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@invalid", *a], cwd=cwd, check=True,
                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            origin = os.path.join(root, "origin.git")
            git(root, "init", "-q", "--bare", origin)
            seed = os.path.join(root, "seed")
            git(root, "init", "-q", "-b", history.DATA_BRANCH, seed)
            g.write_text(os.path.join(seed, "README.md"), "gate-data\n")
            git(seed, "add", "-A")
            git(seed, "commit", "-q", "-m", "start")
            git(seed, "push", "-q", origin, "HEAD:refs/heads/" + history.DATA_BRANCH)
            a, b = os.path.join(root, "a"), os.path.join(root, "b")
            for d in (a, b):   # both check gate-data out before either records, as two parallel jobs do
                git(root, "clone", "-q", "-b", history.DATA_BRANCH, origin, d)
            ra = {"kind": "nightly", "commit": "aaaaaaaaaaaa", "startedUtc": "2026-11-26T10:00:00Z"}
            rb = {"kind": "platform", "commit": "bbbbbbbbbbbb", "startedUtc": "2026-11-26T10:00:05Z"}
            pa, pb = history.store(a, ra), history.store(b, rb)
            old_sleep = history.time.sleep
            history.time.sleep = lambda s: None
            # as on a runner: no user.name anywhere, so a rebase without the bot's identity fails (it did on CI)
            saved = {k: os.environ.get(k) for k in ("GIT_CONFIG_GLOBAL", "GIT_CONFIG_NOSYSTEM")}
            os.environ["GIT_CONFIG_GLOBAL"] = os.devnull
            os.environ["GIT_CONFIG_NOSYSTEM"] = "1"
            try:
                history.publish(a, "record a")
                history.publish(b, "record b")   # its first push is refused: a got there first
            finally:
                history.time.sleep = old_sleep
                for k, v in saved.items():
                    if v is None:
                        os.environ.pop(k, None)
                    else:
                        os.environ[k] = v
            check = os.path.join(root, "check")
            git(root, "clone", "-q", "-b", history.DATA_BRANCH, origin, check)
            self.assertTrue(os.path.exists(os.path.join(check, pa)), pa)
            self.assertTrue(os.path.exists(os.path.join(check, pb)), pb)
            kinds = sorted(r["kind"] for r in history.load_records(check))
            self.assertEqual(kinds, ["nightly", "platform"])
        finally:
            shutil.rmtree(root, ignore_errors=True)


def plat(tree, **legs):
    base = {"release jar": "success", "server (windows-latest)": "success", "server (ubuntu-24.04-arm)": "success",
            "server (macos-latest)": "failure", "client (windows-latest, Mesa llvmpipe)": "skipped"}
    base.update({k.replace("_", " "): v for k, v in legs.items()})
    return {"kind": "platform", "tree": tree, "commit": "p-" + tree, "legs": base, "runUrl": "pu"}


class ReleasePlatform(unittest.TestCase):
    """The release also needs the platform smoke of its tree: the required legs green, the optional ones anything."""

    def test_only_the_required_legs_decide(self):
        self.assertIsNone(release.is_platform_evidence(plat("T"), "T"))   # macOS red, client skipped: still green
        for rec, why in [(plat("U"), "other code"), (full("T"), "not a platform smoke"),
                         (dict(plat("T"), legs={"release jar": "success", "server (windows-latest)": "success"}),
                          "server (ubuntu-24.04-arm) did not run")]:
            self.assertIn(why, release.is_platform_evidence(rec, "T") or "", rec)
        r = plat("T")
        r["legs"]["server (windows-latest)"] = "failure"
        self.assertIn("server (windows-latest) failure", release.is_platform_evidence(r, "T") or "")

    def test_a_run_becomes_a_record_with_every_legs_conclusion(self):
        run = {"run_started_at": "2026-11-26T10:00:00Z", "html_url": "h", "head_branch": "main"}
        jobs = [{"name": "release jar", "conclusion": "success"}, {"name": "server (windows-latest)", "conclusion": "success"},
                {"name": "server (ubuntu-24.04-arm)", "conclusion": "success"},
                {"name": "server (macos-latest)", "conclusion": "failure"}, {"name": "record", "conclusion": None}]
        rec = release.platform_record(run, jobs, "abc", "T")
        self.assertEqual((rec["kind"], rec["tree"], rec["verdict"]), ("platform", "T", "green"))
        self.assertNotIn("record", rec["legs"])
        self.assertIsNone(release.is_platform_evidence(rec, "T"))
        jobs[1]["conclusion"] = "failure"
        self.assertEqual(release.platform_record(run, jobs, "abc", "T")["verdict"], "red")

    def drive(self, before, after, tier_run, plat_run):
        calls = {"tier": 0, "platform": 0}
        recs = [before, after]
        old_tree = g.gate_tree
        g.gate_tree = lambda rev="HEAD", root=g.ROOT: "T"
        clock = [1000.0]
        try:
            code = release.gate("o/r", "HEAD", "neoforge-1.21.8", "/nowhere", 60,
                                dispatch=lambda: calls.__setitem__("tier", calls["tier"] + 1),
                                latest_run=lambda since: tier_run, refetch=lambda: recs.pop(0) if recs else [],
                                sleep=lambda s: clock.__setitem__(0, clock[0] + s), now=lambda: clock[0],
                                platform=(lambda: calls.__setitem__("platform", calls["platform"] + 1),
                                          lambda since: plat_run))
        finally:
            g.gate_tree = old_tree
        return code, calls["tier"], calls["platform"]

    DONE = {"status": "completed", "conclusion": "success", "html_url": "u"}

    def test_both_covered_releases_without_running_anything(self):
        self.assertEqual(self.drive([full("T"), plat("T")], [], None, None), (0, 0, 0))

    def test_a_covered_tier_still_runs_the_missing_smoke_and_needs_it_green(self):
        self.assertEqual(self.drive([full("T")], [full("T"), plat("T")], None, self.DONE), (0, 0, 1))
        red = plat("T")
        red["legs"]["server (ubuntu-24.04-arm)"] = "failure"
        self.assertEqual(self.drive([full("T")], [full("T"), red], None, dict(self.DONE, conclusion="failure")),
                         (1, 0, 1))

    def test_neither_covered_runs_both_at_once_and_needs_both(self):
        self.assertEqual(self.drive([], [full("T", kind="release"), plat("T")], self.DONE, self.DONE), (0, 1, 1))
        self.assertEqual(self.drive([], [plat("T")], self.DONE, self.DONE), (1, 1, 1))          # the tier was red
        self.assertEqual(self.drive([], [full("T", kind="release")], self.DONE, self.DONE), (1, 1, 1))  # smoke red

    def test_a_smoke_of_other_code_does_not_count(self):
        self.assertEqual(self.drive([full("T"), plat("U")], [full("T"), plat("U")], None, self.DONE), (1, 0, 1))

    def test_a_smoke_that_does_not_finish_refuses(self):
        self.assertEqual(self.drive([full("T")], [], None, {"status": "in_progress", "html_url": "u"}), (1, 0, 1))


class FailureExcerpts(unittest.TestCase):
    """A failed or flaky test's server log is printed in the job's console (#244), so it is readable through the Actions
    API with no artifact download."""

    LOG = "\n".join(["[00:00:%02d] [Server thread/INFO] [moddingfromamod/]: line %d" % (i % 60, i) for i in range(300)]
                     + ["[00:05:00] [Server thread/INFO] [minecraft/GameTestServer]: [+++_      ]",
                        "[00:05:01] [Server thread/INFO] [moddingfromamod/]: the clue",
                        "[00:05:02] [Server thread/ERROR] [moddingfromamod/]: moddingfromamod:pkgtest.itworks failed! "
                        "it did not on tick 9"]
                     + ["[00:05:03] after %d" % i for i in range(30)])

    def test_the_excerpt_ends_at_the_failure_and_leaves_progress_bars_out(self):
        ex = run.failure_excerpt(self.LOG, "moddingfromamod:PkgTest.itWorks", before=5, after=2)
        lines = ex.splitlines()
        self.assertIn("the clue", lines[-4])
        self.assertIn("failed! it did not", lines[-3])
        self.assertEqual(["[00:05:03] after 0", "[00:05:03] after 1"], lines[-2:])
        self.assertEqual(8, len(lines), "5 before, the failure, 2 after")
        self.assertFalse(any("[+++_" in ln for ln in lines), "a progress bar is not evidence")

    def test_a_server_that_stopped_ticking_says_where_and_prints_its_stacks(self):
        dump = ["GATE B STALL: no tick for 900 s, stuck in moddingfromamod:pkgtest.itworks",
                'GATE B STALL: "Server thread" WAITING', "GATE B STALL:     at a.B.waits(B.java:7)"]
        log = "\n".join(["[00:00:01] [Server thread/INFO] [moddingfromamod/]: [gt-batch] #4 pkg tests=[x]", "noise"]
                        + ["[00:15:00] [stall/ERROR] [moddingfromamod/stall/]: " + dump[0]] + dump[1:] + dump
                        + ["BUILD FAILED in 15m 48s"])
        a = {"log": g.parse_log(log), "record": None, "timedOut": False}
        self.assertTrue(any("stopped ticking" in p and "pkgtest.itworks" in p for p in run.check_attempt(a, [], [])))
        ex = run.unfinished_excerpt(log)
        self.assertIn("[gt-batch] #4", ex)
        self.assertIn("at a.B.waits(B.java:7)", ex)
        self.assertEqual(1, ex.count("a.B.waits"), "the dump is in the log twice and shown once")
        self.assertNotIn("noise", ex)

    def test_a_server_that_died_with_no_dump_prints_the_end_of_its_log(self):
        ex = run.unfinished_excerpt(self.LOG + "\nthe last word")
        self.assertTrue(ex.endswith("the last word"))
        self.assertNotIn("line 1\n", ex)
        self.assertIsNone(run.unfinished_excerpt(LOG_OK), "a server that printed its result has nothing to explain")
        self.assertIsNone(g.parse_log(LOG_OK)["stall"])

    def test_no_failure_line_is_none(self):
        self.assertIsNone(run.failure_excerpt(self.LOG, "moddingfromamod:pkgtest.another"))

    def test_a_flaky_test_prints_its_first_run_and_a_twice_failed_one_its_retry_too(self):
        out = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, out, True)
        write(out, "run.log", self.LOG.replace("pkgtest.itworks", "pkgtest.itworks") + "\n"
              + "[00:06:00] [Server thread/ERROR] [moddingfromamod/]: moddingfromamod:pkgtest.broken failed! no")
        write(out, "retry-0.log", "[00:07:00] x\n[00:07:01] [Server thread/ERROR] [moddingfromamod/]: "
              "moddingfromamod:pkgtest.broken failed! still no")
        result = {"tests": [
            {"name": "PkgTest.itWorks", "id": "moddingfromamod:pkgtest.itworks", "outcome": "flaky",
             "retry": {"ran": True, "passed": True}},
            {"name": "PkgTest.broken", "id": "moddingfromamod:pkgtest.broken", "outcome": "failed",
             "retry": {"ran": True, "passed": False}},
            {"name": "PkgTest.fine", "id": "moddingfromamod:pkgtest.fine", "outcome": "passed"}],
            "retries": [{"tests": ["PkgTest.broken"], "log": "retry-0.log"}]}
        import contextlib
        import io
        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            run.print_failure_logs(result, out)
        printed = buf.getvalue()
        self.assertEqual(3, printed.count("::group::"), "itWorks (run), broken (run and retry); nothing for fine")
        self.assertEqual(printed.count("::group::"), printed.count("::endgroup::"))
        self.assertIn("the clue", printed)
        self.assertIn("still no", printed, "a test that failed twice shows its retry's log too")
        self.assertNotIn("pkgtest.fine", printed.lower())


class Probes(unittest.TestCase):
    """The failure record keeps what the next failure needs to name its cause (docs/GATE_B.md, "The run record")."""

    def test_a_multi_line_failure_keeps_every_line_and_the_summary_shows_the_first(self):
        err = "the turtle has no name\\nrungs:\\n  1 modify_mob target=turtle"
        res = {"kind": "local", "label": "", "verdict": "red", "problems": [],
               "tests": [{"name": "A.t", "outcome": "failed", "required": True, "error": err}]}
        text = run.summary(res)
        self.assertIn("-- the turtle has no name", text)
        self.assertNotIn("rungs:", text, "the summary line is the first line only")
        self.assertEqual(run.first_line(err), "the turtle has no name")

    def test_a_failed_tests_console_group_prints_its_whole_message_and_its_batch(self):
        d = tempfile.mkdtemp()
        try:
            log = "\n".join(["noise"] * 3 + [
                "[gt-batch] #1 defaultBatch origin (0,1,0) tests=[m:a.x]", "[gt-batch] #1 member m:a.y origin (8,1,0)",
                "[gt-batch] #2 defaultBatch origin (0,1,0) tests=[m:b.z]", "[gt-batch] #2 member m:b.w origin (8,1,0)",
                "m:b.w failed! boom"])
            g.write_text(os.path.join(d, "run.log"), log)
            res = {"tests": [{"name": "B.w", "id": "m:b.w", "outcome": "failed", "error": "boom\\nrungs: 1,2"}],
                   "retries": []}
            import io
            import contextlib
            buf = io.StringIO()
            with contextlib.redirect_stdout(buf):
                run.print_failure_logs(res, d)
            out = buf.getvalue()
            self.assertIn("#2 member m:b.w", out)
            self.assertIn("#2 defaultBatch origin (0,1,0) tests=[m:b.z]", out, "the neighbour is named")
            self.assertIn("#1 defaultBatch", out, "and the batch before it")
            self.assertNotIn("#1 member", out.split("-- the [gt-batch]")[1], "not the earlier batch's members")
            self.assertIn("boom\nrungs: 1,2", out, "the whole message, newlines back")
        finally:
            shutil.rmtree(d)

    def test_a_run_that_dropped_a_rig_is_red_and_names_the_batch(self):
        log = "\n".join(["[gt-batch] #4 b origin (0,1,0) tests=[m:c.one]", "[gt-batch] #4 member m:c.two origin (8,1,0)",
                         "[WARN] rig animator failed for abc -- dropping it rather than throwing every tick"])
        found = run.rig_drops(log)
        self.assertEqual(len(found), 1)
        self.assertIn("m:c.one", found[0])
        self.assertIn("m:c.two", found[0])
        self.assertEqual(run.rig_drops("all fine"), [])

    def test_two_records_of_one_run_are_one_run_and_one_failure(self):
        a = dict(stored("t1", "failed", "2026-11-25T09:00:00Z"), kind="pr", label="pr7", runUrl="u/1")
        b = dict(a, label="run9")
        self.assertEqual(len(history.dedupe([a, b])), 1)
        self.assertEqual(history.flaky(history.dedupe([a, b, dict(stored("t1", "passed", "x"), startedUtc="z")]))
                         .get("AGameTest.t0", {}).get("failures"), 1)
        self.assertEqual(len(history.dedupe([dict(a, runUrl=""), dict(a, runUrl="")])), 2, "no run URL, no merging")

    def test_harvest_does_not_store_a_run_already_stored_under_another_label(self):
        d = tempfile.mkdtemp()
        try:
            a = dict(stored("t1", "failed", "2026-11-25T09:00:00Z"), kind="pr", label="pr7", runUrl="u/1")
            history.store(d, a)
            self.assertIn(history.run_key(dict(a, label="run9")), history.stored_keys(d))
        finally:
            shutil.rmtree(d)

    def test_a_deterministic_red_at_a_tree_with_no_pass_is_not_failing_more(self):
        runs = [dict(stored("t%d" % i, "passed", "2026-11-%02dT09:00:00Z" % (i + 1))) for i in range(7)]
        runs += [dict(stored("tx", "failed", "2026-11-%02dT09:00:00Z" % (i + 10))) for i in range(7)]
        self.assertEqual(history.trend(runs)["AGameTest.t0"]["failRecent"], 0.0)
        runs.append(dict(stored("t0", "passed", "2026-11-30T09:00:00Z")))
        runs.append(dict(stored("tx", "passed", "2026-11-30T10:00:00Z")))
        self.assertGreater(history.trend(runs[-14:] if False else runs)["AGameTest.t0"]["failRecent"], 0.0,
                           "a tree that also passed is a real flake")

    def test_the_repeat_tally_counts_passes_per_test(self):
        mk = lambda o: {"tests": [{"name": "A.t", "outcome": o}, {"name": "A.u", "outcome": "passed"}]}
        self.assertEqual(run.repeat_tally([mk("passed"), mk("failed"), mk("passed")]), ["  2/3  A.t", "  3/3  A.u"])



class ReRun(unittest.TestCase):
    """A pull request's re-run picks only what changed since the merge its last run tested, plus what it left red."""

    def setUp(self):
        import selection
        self.sel = selection
        self.root = tempfile.mkdtemp()
        self.env = dict(os.environ, GIT_AUTHOR_NAME="t", GIT_AUTHOR_EMAIL="t@t", GIT_COMMITTER_NAME="t",
                        GIT_COMMITTER_EMAIL="t@t")
        self.git("init", "-q", "-b", "main")
        self.a = self.commit("a.txt", "main")

    def git(self, *args):
        import subprocess
        return subprocess.run(["git", *args], cwd=self.root, env=self.env, check=True,
                              stdout=subprocess.PIPE).stdout.decode().strip()

    def commit(self, path, text):
        with open(os.path.join(self.root, path), "w") as f:
            f.write(text)
        self.git("add", path)
        self.git("commit", "-q", "-m", path)
        return self.git("rev-parse", "HEAD")

    def merge(self, main, pr):
        """GitHub's refs/pull/N/merge: main and the PR's head, merged."""
        tree = self.git("merge-tree", "--write-tree", main, pr).split()[0]
        return self.git("commit-tree", tree, "-p", main, "-p", pr, "-m", "merge")

    RED = {"verdict": "red", "executed": 9, "tests": [
        {"name": "FooGameTest.amethod", "required": True, "outcome": "failed"},
        {"name": "BarGameTest.amethod", "required": True, "outcome": "flaky"},
        {"name": "BazGameTest.amethod", "required": True, "outcome": "passed"}]}

    def test_changes_since_the_tested_merge_on_both_sides_and_what_was_red(self):
        self.git("checkout", "-q", "-b", "pr")
        p1 = self.commit("p.txt", "one")
        m1 = self.merge(self.a, p1)
        self.assertEqual([self.a, p1], self.sel.tested_sides(m1, root=self.root))
        p2 = self.commit("q.txt", "the fix")
        self.git("checkout", "-q", "main")
        a2 = self.commit("c.txt", "main moved")
        m2 = self.merge(a2, p2)
        got, why = self.sel.last_tested({"tested": [self.a, p1]}, self.RED, p2, root=self.root)
        self.assertIsNone(why)
        since, red = got
        self.assertEqual(["FooGameTest"], red, "only a test that stayed red is run again for that alone")
        paths = sorted(c.path for c in self.sel.changes_between(since, m2, root=self.root, since=True))
        self.assertEqual(["c.txt", "q.txt"], paths, "the PR's new commit AND main's, not p.txt again")

    def test_a_rewritten_branch_or_a_run_that_never_ran_gets_the_full_pick(self):
        self.git("checkout", "-q", "-b", "pr")
        p1 = self.commit("p.txt", "one")
        self.git("checkout", "-q", "main")
        self.git("checkout", "-q", "-b", "pr2")
        p1b = self.commit("p.txt", "rewritten")
        got, why = self.sel.last_tested({"tested": [self.a, p1]}, self.RED, p1b, root=self.root)
        self.assertIsNone(got)
        self.assertIn("rewritten", why)
        got, why = self.sel.last_tested({"tested": [self.a, p1]}, {"verdict": "error", "executed": 0}, p1,
                                        root=self.root)
        self.assertIsNone(got)
        self.assertIn("never got as far", why)
        got, why = self.sel.last_tested({}, self.RED, p1, root=self.root)
        self.assertIsNone(got)
        got, why = self.sel.last_tested(None, None, p1, root=self.root)
        self.assertIn("no earlier run", why)

if __name__ == "__main__":
    unittest.main(verbosity=1)

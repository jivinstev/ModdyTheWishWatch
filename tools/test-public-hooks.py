#!/usr/bin/env python3
"""Tests for tools/public-hooks/ under every bash this machine has: macOS's /bin/bash (3.2) when present, and the
bash on PATH (5.x on Linux CI). Hermetic: every repo is a temp dir, HOME is a temp dir, every name and token is built
at run time by concatenation, and no output may carry one.

    python3 tools/test-public-hooks.py

The hooks start with `#!/usr/bin/env bash`, so git runs them with the first bash on PATH; each case puts the bash
under test first. A hook that CRASHES exits non-zero too, which reads like a refusal; so a clean push must pass, and
every refusal must say REFUSED and carry no shell error. (pre-push once expanded an empty array under `set -u`, which
bash 3.2 calls an unbound variable: every push from a Mac failed, and the refusal tests stayed green.)
"""
import importlib.util
import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
TOOLS = ("leak-scan.py", "secret-scan.py", "secret_patterns.py", "licence-scan.py", "licence-rules.json")
SHELL_ERRORS = ("unbound variable", "bad substitution", "syntax error", "command not found", "invalid option")

_spec = importlib.util.spec_from_file_location("_test_secret_scan", HERE / "test-secret-scan.py")
_tss = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(_tss)
rnd = _tss.rnd                     # a token that looks minted, from a hash stream (never a real one)


def bashes():
    """Each distinct bash to run the hooks under: /bin/bash (macOS ships 3.2 there) and the one on PATH."""
    found = []
    for b in ("/bin/bash", shutil.which("bash")):
        if b and os.path.isfile(b) and os.path.realpath(b) not in [os.path.realpath(f) for f in found]:
            found.append(b)
    return found


class PublicHooksTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(prefix="public-hooks-test-"))

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def make_repo(self, bash):
        """A clone with the hooks installed, a bare remote, and an env whose first bash on PATH is BASH."""
        case = Path(tempfile.mkdtemp(dir=self.tmp))
        shim, home, repo, bare = case / "bin", case / "home", case / "repo", case / "bare.git"
        for d in (shim, home, repo / "tools"):
            d.mkdir(parents=True)
        (shim / "bash").symlink_to(bash)
        env = {k: v for k, v in os.environ.items()
               if not k.endswith(("_KEY", "_TOKEN", "_SECRET", "_PASSWORD", "_B64")) and k != "FORBIDDEN_NAMES"}
        env.update(PATH=f"{shim}{os.pathsep}{env.get('PATH', '')}", HOME=str(home), MODDY_FORBIDDEN_FILE="",
                   GIT_CONFIG_NOSYSTEM="1", GIT_AUTHOR_NAME="t", GIT_AUTHOR_EMAIL="t@example.invalid",
                   GIT_COMMITTER_NAME="t", GIT_COMMITTER_EMAIL="t@example.invalid")
        # The hooks really run under BASH: `env bash` must find it.
        want = subprocess.run([bash, "-c", "echo $BASH_VERSION"], capture_output=True, text=True).stdout
        got = subprocess.run(["/usr/bin/env", "bash", "-c", "echo $BASH_VERSION"], capture_output=True, text=True,
                             env=env).stdout
        self.assertEqual(got, want, "the shim did not put the bash under test first on PATH")
        shutil.copytree(HERE / "public-hooks", repo / "tools" / "public-hooks")
        for f in TOOLS:
            shutil.copy2(HERE / f, repo / "tools" / f)
        (repo / "THIRD_PARTY.md").write_text("| file | source | licence | why |\n|---|---|---|---|\n")
        self.run_git(env, case, "init", "-q", "-b", "main", str(repo))
        self.run_git(env, case, "init", "-q", "--bare", str(bare))
        self.run_git(env, repo, "remote", "add", "origin", str(bare))
        r = subprocess.run([bash, "tools/public-hooks/install.sh"], cwd=repo, capture_output=True, text=True, env=env)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertEqual(self.run_git(env, repo, "config", "core.hooksPath").stdout.strip(), "tools/public-hooks")
        return repo, env

    @staticmethod
    def run_git(env, cwd, *args, check=True):
        return subprocess.run(["git", *args], cwd=cwd, capture_output=True, text=True, env=env, check=check)

    def assert_passes(self, r, what):
        self.assertEqual(r.returncode, 0, f"{what} was refused: {r.stderr}")
        self.assert_no_shell_error(r)

    def assert_refused(self, r, what, hook, secret):
        self.assertNotEqual(r.returncode, 0, f"{hook} let {what} through")
        self.assertIn(f"{hook}: REFUSED", r.stderr, f"{hook} failed without refusing: {r.stderr}")
        self.assert_no_shell_error(r)
        self.assertNotIn(secret.lower(), (r.stdout + r.stderr).lower(), f"{hook} printed what it matched")

    def assert_no_shell_error(self, r):
        for e in SHELL_ERRORS:
            self.assertNotIn(e, r.stderr, f"a hook crashed in bash: {r.stderr}")

    def each_bash(self, body):
        found = bashes()
        self.assertTrue(found, "no bash on this machine")
        for bash in found:
            with self.subTest(bash=bash):
                body(*self.make_repo(bash))

    def test_a_clean_commit_and_push_pass(self):
        def body(repo, env):
            self.assert_passes(self.run_git(env, repo, "add", "-A"), "add")
            self.assert_passes(self.run_git(env, repo, "commit", "-qm", "the tools", check=False), "a clean commit")
            self.assert_passes(self.run_git(env, repo, "push", "-q", "origin", "main", check=False), "a clean push")
            (repo / "ok.txt").write_text("nothing private\n")
            self.run_git(env, repo, "add", "ok.txt")
            self.assert_passes(self.run_git(env, repo, "commit", "-qm", "clean", check=False), "a clean commit")
            self.assert_passes(self.run_git(env, repo, "push", "-q", "origin", "main", check=False),
                               "a clean update of a pushed branch")
            self.run_git(env, repo, "checkout", "-q", "-b", "topic")
            self.assert_passes(self.run_git(env, repo, "push", "-q", "origin", "topic", check=False),
                               "a new branch with nothing new on it")
        self.each_bash(body)

    def test_a_name_from_FORBIDDEN_NAMES_is_refused(self):
        name = "Quilla" + "thorne"
        def body(repo, env):
            self.run_git(env, repo, "add", "-A")
            self.run_git(env, repo, "commit", "-qm", "the tools")
            self.run_git(env, repo, "push", "-q", "origin", "main")
            env = dict(env, FORBIDDEN_NAMES="Someone Else," + name)
            (repo / "notes.txt").write_text("thanks to " + name + " for the idea\n")
            self.run_git(env, repo, "add", "notes.txt")
            self.assert_refused(self.run_git(env, repo, "commit", "-qm", "notes", check=False),
                                "a forbidden name in a file", "pre-commit", name)
            self.run_git(env, repo, "reset", "-q", "notes.txt")   # a clean index: only the message carries it
            self.assert_refused(self.run_git(env, repo, "commit", "-q", "--allow-empty", "-m", "for " + name,
                                             check=False), "a forbidden name in a message", "commit-msg", name)
            self.run_git(env, repo, "add", "notes.txt")
            self.run_git(env, repo, "commit", "-qm", "notes", "--no-verify")
            self.assert_refused(self.run_git(env, repo, "push", "-q", "origin", "main", check=False),
                                "a forbidden name in a commit", "pre-push", name)
        self.each_bash(body)

    def test_a_term_from_the_configured_forbidden_list_is_refused(self):
        term = "glimmer" + "vault"
        def body(repo, env):
            self.run_git(env, repo, "add", "-A")
            self.run_git(env, repo, "commit", "-qm", "the tools")
            self.run_git(env, repo, "push", "-q", "origin", "main")
            listed = repo.parent / "forbidden.txt"            # outside the clone, as a maintainer keeps it
            listed.write_text("[private]\n" + term + "\n")
            self.run_git(env, repo, "config", "moddy.forbidden", str(listed))
            (repo / "plan.txt").write_text("deploy to " + term + " tonight\n")
            self.run_git(env, repo, "add", "plan.txt")
            self.run_git(env, repo, "commit", "-qm", "plan", "--no-verify")
            self.assert_refused(self.run_git(env, repo, "push", "-q", "origin", "main", check=False),
                                "a term from moddy.forbidden", "pre-push", term)
            listed.unlink()                                   # a configured list that is gone refuses, never skips
            self.run_git(env, repo, "reset", "-q", "--hard", "HEAD~1")
            (repo / "ok.txt").write_text("nothing private\n")
            self.run_git(env, repo, "add", "ok.txt")
            self.run_git(env, repo, "commit", "-qm", "clean", "--no-verify")
            self.assert_refused(self.run_git(env, repo, "push", "-q", "origin", "main", check=False),
                                "a push with its configured forbidden list missing", "pre-push", term)
        self.each_bash(body)

    def test_a_token_is_refused(self):
        tok = "gh" + "p_" + rnd(36, seed="public-hooks")
        def body(repo, env):
            self.run_git(env, repo, "add", "-A")
            self.run_git(env, repo, "commit", "-qm", "the tools")
            self.run_git(env, repo, "push", "-q", "origin", "main")
            (repo / "conf.py").write_text("TOKEN_VALUE = '" + tok + "'\n")
            self.run_git(env, repo, "add", "conf.py")
            self.assert_refused(self.run_git(env, repo, "commit", "-qm", "conf", check=False),
                                "a token in a file", "pre-commit", tok)
            self.run_git(env, repo, "commit", "-qm", "conf", "--no-verify")
            (repo / "conf.py").write_text("TOKEN_VALUE = None\n")
            self.run_git(env, repo, "commit", "-qam", "takes it out again", "--no-verify")
            self.assert_refused(self.run_git(env, repo, "push", "-q", "origin", "main", check=False),
                                "a token in the history", "pre-push", tok)
        self.each_bash(body)


if __name__ == "__main__":
    unittest.main()

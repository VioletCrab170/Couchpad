"""Protocol tests for CouchpadAgent.exe, run against the real built agent.

    python agent/test_agent.py

Starts the agent on test ports in dry-run mode (power actions are logged,
not performed) with a throwaway pairing code, then talks to it the way the
phone does. It changes the system volume briefly and puts it back.
"""
import base64
import hashlib
import hmac
import json
import os
import socket
import subprocess
import sys
import time
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
# Override when the installed agent is running and locks bin\ (build.ps1 -Out ...).
EXE = os.environ.get("COUCHPAD_AGENT_EXE") or os.path.join(HERE, "bin", "CouchpadAgent.exe")
PORT = 48620
CODE = "246810"


class Link:
    def __init__(self, port=PORT):
        self.sock = socket.create_connection(("127.0.0.1", port), timeout=5)
        self.sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        self.buf = b""

    def send(self, **msg):
        self.sock.sendall((json.dumps(msg) + "\n").encode())

    def recv(self, timeout=5.0):
        self.sock.settimeout(timeout)
        while b"\n" not in self.buf:
            chunk = self.sock.recv(65536)
            if not chunk:
                raise ConnectionError("agent closed the connection")
            self.buf += chunk
        line, self.buf = self.buf.split(b"\n", 1)
        return json.loads(line)

    def wait_for(self, kind, timeout=5.0, pred=lambda m: True):
        end = time.time() + timeout
        while time.time() < end:
            m = self.recv(end - time.time())
            if m.get("t") == kind and pred(m):
                return m
        raise TimeoutError(f"no {kind!r} message")

    def auth(self, code=CODE):
        hello = self.recv()
        mac = hmac.new(code.encode(), hello["nonce"].encode(), hashlib.sha256).hexdigest()
        self.send(t="auth", mac=mac, device="unit-test")
        return hello

    def close(self):
        self.sock.close()


class AgentTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.proc = subprocess.Popen([EXE, "--no-tray", "--dry-run", "--loopback", "--console", "--port", str(PORT), "--code", CODE],
                                    # Never PIPE without reading it: a full pipe blocks the agent's logging.
                                    stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        for _ in range(50):
            try:
                socket.create_connection(("127.0.0.1", PORT), timeout=0.2).close()
                return
            except OSError:
                time.sleep(0.1)
        raise RuntimeError("agent did not start")

    @classmethod
    def tearDownClass(cls):
        cls.proc.kill()

    def authed(self):
        link = Link()
        link.auth()
        welcome = link.wait_for("welcome")
        return link, welcome

    def test_discovery_reply(self):
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.settimeout(3)
        s.sendto(b"COUCHPAD?", ("127.0.0.1", PORT + 1))
        data, _ = s.recvfrom(4096)
        reply = json.loads(data)
        self.assertEqual("couchpad", reply["t"])
        self.assertEqual(PORT, reply["port"])
        self.assertTrue(reply["name"])
        s.close()

    def test_hello_has_fresh_nonce(self):
        a, b = Link(), Link()
        na, nb = a.recv()["nonce"], b.recv()["nonce"]
        self.assertEqual(32, len(na))
        self.assertNotEqual(na, nb)
        a.close(); b.close()

    def test_wrong_code_is_denied_and_closed(self):
        link = Link()
        link.auth(code="000000")
        self.assertEqual("denied", link.recv()["t"])
        with self.assertRaises((ConnectionError, OSError)):
            link.recv(2)

    def test_commands_before_auth_close_the_link(self):
        link = Link()
        link.recv()
        link.send(t="power", a="shutdown")
        with self.assertRaises((ConnectionError, OSError)):
            link.recv(2)

    def test_welcome_and_first_state(self):
        link, welcome = self.authed()
        self.assertEqual(socket.gethostname().upper(), welcome["name"].upper())
        self.assertGreater(welcome["screen"]["w"], 0)
        self.assertGreater(welcome["screen"]["hz"], 0)
        self.assertTrue(welcome["dry"])
        state = link.wait_for("state")
        self.assertIn("vol", state)
        self.assertIn("muted", state)
        self.assertIn("media", state)
        link.close()

    def test_welcome_always_comes_before_any_state(self):
        # Regression: the state pusher used to slip a "state" line in before "welcome".
        for _ in range(15):
            link = Link()
            link.auth()
            self.assertEqual("welcome", link.recv()["t"])
            link.close()

    def test_ping_pong(self):
        link, _ = self.authed()
        link.send(t="ping", n=42)
        self.assertEqual(42, link.wait_for("pong")["n"])
        link.close()

    def test_volume_set_and_restore(self):
        link, _ = self.authed()
        start = link.wait_for("state")
        if start["vol"] < 0:
            self.skipTest("no audio device")
        target = 30 if start["vol"] != 30 else 34
        link.send(t="volume", level=target)
        st = link.wait_for("state", pred=lambda m: m["vol"] == target)
        self.assertFalse(st["muted"])
        link.send(t="mute", on=True)
        link.wait_for("state", pred=lambda m: m["muted"])
        link.send(t="mute", on=False)
        link.wait_for("state", pred=lambda m: not m["muted"])
        link.send(t="volume", level=start["vol"])
        link.wait_for("state", pred=lambda m: m["vol"] == start["vol"])
        if start["muted"]:
            link.send(t="mute", on=True)
            link.wait_for("state", pred=lambda m: m["muted"])
        link.close()

    def test_power_is_acknowledged_in_dry_run(self):
        link, _ = self.authed()
        for action in ("lock", "sleep", "restart", "shutdown"):
            link.send(t="power", a=action)
            ack = link.wait_for("ack", pred=lambda m: m.get("for") == "power")
            self.assertEqual(action, ack["a"])
            self.assertTrue(ack["dry"])
        link.close()

    def test_media_state_shape(self):
        link, _ = self.authed()
        st = link.wait_for("state")
        if st["media"] is None:
            self.skipTest("nothing playing on this PC")
        m = st["media"]
        for key in ("title", "artist", "app", "playing", "pos", "dur", "at"):
            self.assertIn(key, m)
        link.close()

    def test_hid_mouse_report_is_accepted(self):
        # A zero-movement mouse report: exercises decoding without moving anything.
        link, _ = self.authed()
        link.send(t="hid", id=2, d=base64.b64encode(bytes([0, 0, 0, 0, 0])).decode())
        link.send(t="ping", n=7)
        self.assertEqual(7, link.wait_for("pong")["n"])  # link survived the report
        link.close()

    def test_garbage_lines_are_ignored(self):
        link, _ = self.authed()
        link.sock.sendall(b"not json\n{\"t\":\"nope\"}\n")
        link.send(t="ping", n=9)
        self.assertEqual(9, link.wait_for("pong")["n"])
        link.close()

    def test_zz_five_wrong_codes_lock_pairing(self):
        # Runs last (zz): it locks pairing for a minute.
        for _ in range(5):
            link = Link()
            link.auth(code="111111")
            link.recv()
            link.close()
        link = Link()
        link.auth()  # even the right code is refused while locked
        denied = link.recv()
        self.assertEqual("denied", denied["t"])
        self.assertIn("Too many", denied["reason"])


if __name__ == "__main__":
    unittest.main(verbosity=2)

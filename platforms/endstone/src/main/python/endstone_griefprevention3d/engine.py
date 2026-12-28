"""Private process boundary between Bedrock's native runtime and the Java claim engine."""
import json
import os
from pathlib import Path
from queue import Empty, Queue
import subprocess
from threading import Lock, Thread


class EngineError(RuntimeError):
    pass


class Engine:
    def __init__(self, directory: Path, online: bool, inspect=None):
        self.inspect = inspect
        if not online and os.environ.get("GP3D_ENDSTONE_OFFLINE_TEST") != "1":
            raise EngineError("Offline mode requires a separate, isolated GP3D test server")
        # Never load Bedrock's injected native libraries into the JVM.
        env = {k: v for k, v in os.environ.items()
               if k not in {"LD_PRELOAD", "LD_LIBRARY_PATH", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS"}}
        java = env.get("GP3D_JAVA", "java")
        # Stdout carries one JSON reply per request. A HotSpot warning (e.g.
        # shared /tmp/hsperfdata across PID namespaces) can precede the greeting.
        self._server = subprocess.Popen(
            [java, "-Xlog:all=off:stdout", "-Xlog:all=warning:stderr",
             "-Xms16m", "-Xmx256m", "-XX:ActiveProcessorCount=2", "-jar",
             str(Path(__file__).with_name("claims.jar").resolve()), str(directory.resolve()),
             "online" if online else "offline-test"],
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, env=env, text=True, encoding="utf-8",
        )
        self._lock = Lock()
        self._work = Queue()
        self._answers = Queue()
        self._thread = Thread(target=self._pump, name="GP3D claims", daemon=True)
        self._thread.start()
        try:
            hello = self._receive(15)
            if hello.get("ready") != 1:
                raise EngineError("Incompatible GP3D engine")
            self.kit = hello["kit"]
            self.commands = frozenset(hello["commands"])
        except Exception:
            self.close()
            raise

    def _pump(self):
        # Put both pipe operations under the caller's deadline, including a blocked write.
        try:
            self._answers.put(self._server.stdout.readline())
            while (request := self._work.get()) is not None:
                self._server.stdin.write(request + "\n")
                self._server.stdin.flush()
                self._answers.put(self._server.stdout.readline())
        except (OSError, ValueError):
            self._answers.put("")

    def _receive(self, timeout):
        try:
            result = json.loads(self._answers.get(timeout=timeout))
            if not isinstance(result, dict):
                raise ValueError("Invalid response")
            return result
        except (Empty, ValueError) as error:
            # A late decision must never be applied to the following event.
            self.close()
            raise EngineError("GP3D claim engine stopped or timed out") from error

    def call(self, op, **fields):
        with self._lock:
            if self._server.poll() is not None:
                raise EngineError("GP3D claim engine is unavailable")
            self._work.put(json.dumps({"op": op, **fields}, allow_nan=False))
            reply = self._receive(3)
            if "inspect" in reply:
                # Read native world state here on the server thread. The worker
                # only handles pipe I/O and cannot safely access Bedrock blocks.
                status = "unloaded"
                if self.inspect:
                    try:
                        status = self.inspect(fields["world"], reply["inspect"], reply["floor"], reply["ceiling"])
                    except Exception:
                        # Complete the exchange even on a failed block lookup so the
                        # next request cannot be consumed as an inspection result.
                        status = "unloaded"
                self._work.put(status if status in ("linked", "dispenser", "rail", "clear", "large") else "unloaded")
                reply = self._receive(3)
            return reply

    def close(self):
        self._work.put(None)
        if self._server.poll() is None:
            self._server.terminate()
            try:
                self._server.wait(timeout=2)
            except subprocess.TimeoutExpired:
                self._server.kill()
                self._server.wait()
        self._thread.join(timeout=2)
        self._server.stdin.close()
        self._server.stdout.close()

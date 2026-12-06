"""Minimal client for the EXISTING localhost ADB server (owner-run scripts only).

Original protocol client: never launches adb.exe, never starts or stops a server and never
retries a connection. Follows FightNight3OGX's server-ownership and one-device rules.
"""
import socket
import struct
import time

MAX_REPLY = 16 * 1024 * 1024


def _exact(sock, n):
    data = b""
    while len(data) < n:
        chunk = sock.recv(n - len(data))
        if not chunk:
            raise RuntimeError("ADB server closed the connection")
        data += chunk
    return data


def _request(sock, command):
    raw = command.encode()
    sock.sendall(f"{len(raw):04x}".encode() + raw)
    status = _exact(sock, 4)
    if status == b"FAIL":
        raise RuntimeError(_exact(sock, int(_exact(sock, 4), 16)).decode(errors="replace"))
    if status != b"OKAY":
        raise RuntimeError("Unexpected ADB protocol response")


def _connect(timeout=15):
    return socket.create_connection(("127.0.0.1", 5037), timeout=timeout)


def devices():
    with _connect() as s:
        _request(s, "host:devices-l")
        return _exact(s, int(_exact(s, 4), 16)).decode()


def pick_device(serial=None):
    """Exactly one authorized device, or the requested serial. One attempt; no retries.

    When other devices share the ADB server (another project's emulator), the serial comes from
    the argument or the EN_ADB_SERIAL environment variable; nothing is guessed."""
    import os
    serial = serial or os.environ.get("EN_ADB_SERIAL") or None
    ready = [x.split()[0] for x in devices().splitlines() if len(x.split()) >= 2 and x.split()[1] == "device"]
    if serial:
        if serial not in ready:
            raise RuntimeError("Selected device is not connected and authorized")
        return serial
    if len(ready) != 1:
        raise RuntimeError("Connect exactly one authorized device, or supply --serial. No retries performed.")
    return ready[0]


def _transport(serial, timeout=15):
    s = _connect(timeout)
    _request(s, "host:transport:" + serial)
    return s


def stream(serial, service, timeout=15):
    """Run a service (e.g. 'shell:ls') and return its whole output."""
    with _transport(serial, timeout) as s:
        _request(s, service)
        chunks, size = [], 0
        while True:
            data = s.recv(65536)
            if not data:
                break
            size += len(data)
            if size > MAX_REPLY:
                raise RuntimeError("Unexpectedly large ADB response")
            chunks.append(data)
        return b"".join(chunks)


def exec_in(serial, command, source, timeout=600):
    """Run a command with a local file as its standard input (like `adb exec-in`).

    Used to write into folders the sync service may not create, such as an app's
    Android/data folder: exec_in(serial, "cat > '/sdcard/Android/data/pkg/files/x'", path).
    Returns whatever the command printed.
    """
    with _transport(serial, timeout) as s:
        _request(s, "exec:" + command)
        with open(source, "rb") as f:
            while True:
                data = f.read(1 << 20)
                if not data:
                    break
                s.sendall(data)
        s.shutdown(socket.SHUT_WR)
        chunks = []
        while True:
            data = s.recv(65536)
            if not data:
                break
            chunks.append(data)
        return b"".join(chunks)


def push(serial, source, destination, mode=0o644):
    with _transport(serial) as s:
        _request(s, "sync:")
        path = f"{destination},{0o100000 | mode}".encode()
        s.sendall(b"SEND" + struct.pack("<I", len(path)) + path)
        with open(source, "rb") as f:
            while True:
                data = f.read(65536)
                if not data:
                    break
                s.sendall(b"DATA" + struct.pack("<I", len(data)) + data)
        s.sendall(b"DONE" + struct.pack("<I", int(time.time())))
        status = _exact(s, 4)
        length = struct.unpack("<I", _exact(s, 4))[0]
        if status != b"OKAY":
            raise RuntimeError(_exact(s, length).decode(errors="replace"))
        s.sendall(b"QUIT" + struct.pack("<I", 0))

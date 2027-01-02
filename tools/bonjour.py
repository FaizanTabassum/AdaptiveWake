"""Resolve Android wireless debugging services via macOS Bonjour when ADB misses them."""
import concurrent.futures
import ipaddress
import os
import pty
import re
import select
import socket
import subprocess
import sys


def browse(kind):
    service = "_adb-tls-" + kind + "._tcp"
    # dns-sd is a continuous monitor. Use a terminal so it flushes each record.
    master, slave = pty.openpty()
    try:
        with subprocess.Popen(["/usr/bin/dns-sd", "-Z", service, "local."],
                              stdout=slave, stderr=subprocess.DEVNULL) as proc:
            try:
                proc.wait(timeout=2)
            except subprocess.TimeoutExpired:
                proc.terminate()
                proc.wait()
        data = b""
        while select.select([master], [], [], 0)[0]:
            chunk = os.read(master, 4096)
            if not chunk:
                break
            data += chunk
    finally:
        os.close(master)
        os.close(slave)
    for line in data.decode(errors="replace").splitlines():
        match = re.match(r"^(\S+)\s+(?:IN\s+)?SRV\s+\d+\s+\d+\s+(\d+)\s+(\S+)", line.strip())
        if not match:
            continue
        name, port, target = match.groups()
        if not target.rstrip(".").lower().endswith(".local") or not 0 < int(port) <= 65535:
            continue
        try:
            address = ipaddress.IPv4Address(socket.gethostbyname(target))
        except OSError:
            continue
        if address.is_private and not address.is_loopback and not address.is_unspecified:
            print(name.split("._adb-tls-")[0], service, f"{address}:{port}")


if __name__ == "__main__":
    with concurrent.futures.ThreadPoolExecutor(2) as pool:
        list(pool.map(browse, ("pairing", "connect") if sys.argv[1] == "pair" else ("connect",)))

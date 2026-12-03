import ctypes
import socket
import struct
import psutil

from config import PROCESS_NAME

MIB_TCP_STATE_DELETE_TCB = 12


class MIB_TCPROW(ctypes.Structure):
    _fields_ = [
        ("dwState", ctypes.c_ulong),
        ("dwLocalAddr", ctypes.c_ulong),
        ("dwLocalPort", ctypes.c_ulong),
        ("dwRemoteAddr", ctypes.c_ulong),
        ("dwRemotePort", ctypes.c_ulong),
    ]


def close_game_match_connections() -> int:
    iphlpapi = ctypes.windll.iphlpapi
    closed_count = 0

    for proc in psutil.process_iter(["name"]):
        try:
            name = proc.info.get("name") or ""
            if name.lower() != PROCESS_NAME.lower():
                continue

            for conn in proc.net_connections(kind="tcp"):
                if conn.status == psutil.CONN_ESTABLISHED and conn.raddr:
                    if conn.raddr.port == 1119:
                        continue

                    row = MIB_TCPROW()
                    row.dwState = MIB_TCP_STATE_DELETE_TCB
                    row.dwLocalAddr = struct.unpack("<L", socket.inet_aton(conn.laddr.ip))[0]
                    row.dwLocalPort = socket.htons(conn.laddr.port)
                    row.dwRemoteAddr = struct.unpack("<L", socket.inet_aton(conn.raddr.ip))[0]
                    row.dwRemotePort = socket.htons(conn.raddr.port)

                    if iphlpapi.SetTcpEntry(ctypes.byref(row)) == 0:
                        closed_count += 1
        except (psutil.AccessDenied, psutil.NoSuchProcess, psutil.ZombieProcess):
            pass

    return closed_count

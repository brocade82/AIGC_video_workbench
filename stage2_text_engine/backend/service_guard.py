"""防止同一工作区重复启动同端口的阶段二，Windows 下也不复用监听端口。"""
import os
import socket
from contextlib import contextmanager
from pathlib import Path


class Stage2AlreadyRunning(RuntimeError):
    pass


def _lock(handle):
    if os.name == 'nt':
        import msvcrt
        handle.seek(0)
        msvcrt.locking(handle.fileno(), msvcrt.LK_NBLCK, 1)
    else:
        import fcntl
        fcntl.flock(handle.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)


@contextmanager
def stage2_service_guard(host, port, runtime_dir):
    directory = Path(runtime_dir)
    directory.mkdir(parents=True, exist_ok=True)
    path = directory / f'stage2-{port}.lock'
    # 每个进程持有同一个文件锁；进程结束后操作系统自动释放，不依赖陈旧 PID 文件。
    with path.open('a+b') as handle:
        if path.stat().st_size == 0:
            handle.write(b'0')
            handle.flush()
        try:
            _lock(handle)
        except OSError as error:
            raise Stage2AlreadyRunning(f'端口 {port} 的阶段二已在运行，不能重复启动。') from error
        try:
            # 同时发现旧版本/其他入口已经启动的服务，不只检查新版本的文件锁。
            with socket.socket(socket.AF_INET6 if ':' in host else socket.AF_INET, socket.SOCK_STREAM) as probe:
                if os.name == 'nt':
                    probe.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
                probe.bind((host, port))
        except OSError as error:
            raise Stage2AlreadyRunning(
                f'端口 {port} 已被占用，本窗口没有启动新的阶段二。'
                '请使用原阶段二窗口，或先关闭原服务再启动；进度副本位于 logs/stage2.progress.log。') from error
        yield

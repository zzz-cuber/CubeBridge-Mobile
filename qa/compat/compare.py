# SPDX-License-Identifier: GPL-3.0-only
"""Offline compatibility with beta.18. Use a local checkout containing its tag."""
import argparse
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory

OLD = "31473da45be3a8b9c878f3d9ecb51355d782a66a"
ROOT = Path(__file__).resolve().parents[2]
SRC = Path("src/cn/cubebridge/mobile")
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--repo", type=Path, default=ROOT, help="local repository with beta.18 tag")
parser.add_argument("--jdk", type=Path, help="JDK bin directory")
args = parser.parse_args()


def git(*argv):
    return subprocess.check_output(["git", *argv], cwd=args.repo)


def replay(version, source, folder):
    classes = folder / version
    classes.mkdir()
    test = Path(__file__).resolve().parent / "GanCompatibility.java"
    def tool(name):
        return str(args.jdk.resolve() / name) if args.jdk else name
    subprocess.run([tool("javac"), "-encoding", "UTF-8", "-proc:none",
                    "-sourcepath", source, "-d", classes, test], check=True, cwd=folder)
    subprocess.run([tool("java"), "-cp", classes, "cn.cubebridge.mobile.GanCompatibility",
                    version], check=True, cwd=folder)


if git("rev-parse", "v0.2.0-beta.18^{commit}").decode().strip() != OLD:
    raise RuntimeError("unexpected baseline version")
with TemporaryDirectory() as temp:
    root = Path(temp)
    (root / SRC).mkdir(parents=True)
    for path in git("ls-tree", "-r", "--name-only", OLD, "--", SRC.as_posix()).decode().splitlines():
        p = Path(path)
        if p.parent == SRC and p.suffix == ".java":
            (root / p).write_bytes(git("show", OLD + ":" + path))
    replay("18", root / "src", root)
    replay("current", ROOT / "src", root)
    files = sorted(root.glob("*.18.bin"))
    if len(files) != 12:
        raise RuntimeError("incomplete matrix")
    for case in files:
        newer = root / case.name.replace(".18.bin", ".current.bin")
        if newer.read_bytes() != case.read_bytes():
            raise AssertionError("different logical stream for " + case.name)
        print("PASS", case.name.split(".")[0], "1024 moves + 1024 states")
    print("beta.18 compatibility PASS: 12 streams, 12288 moves, 12288 states")

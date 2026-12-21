"""Verify a RoadLens directory with only the Python 3 standard library.
Optional --decode uses a locally installed ffmpeg to decode one frame per video.
"""
import argparse
import csv
import hashlib
import json
import pathlib
import shutil
import subprocess
import sys

def check(root, decode=False):
    root = root.resolve()
    manifest = json.loads((root / "export_manifest.json").read_text(encoding="utf-8"))
    seen = set()
    total = 0
    issues = []
    videos = 0
    for item in manifest["files"]:
        relative = pathlib.PurePosixPath(item["path"])
        name = item.get("savedName") or relative.name
        target = (root / relative.parent / name).resolve()
        if root not in target.parents or target in seen:
            raise ValueError("Unexpected or duplicate path in manifest")
        seen.add(target)
        if not target.is_file():
            issues.append("缺少文件 " + str(relative))
            continue
        digest = hashlib.sha256()
        with target.open("rb") as stream:
            for block in iter(lambda: stream.read(1 << 20), b""):
                digest.update(block)
        total += target.stat().st_size
        if target.stat().st_size != item["bytes"] or digest.hexdigest() != item["sha256"]:
            issues.append("内容不同 " + str(relative))
            continue
        if target.suffix.lower() == ".mp4":
            videos += 1
            if decode:
                result = subprocess.run(["ffmpeg","-nostdin","-v","error","-xerror","-i",str(target),
                                         "-frames:v","1","-f","null","-"], check=False)
                if result.returncode:
                    issues.append("无法解码 " + str(relative))
        if relative.name == "video_frames.csv":
            metadata = target.with_name("session.json")
            if metadata.is_file():
                data = json.loads(metadata.read_text(encoding="utf-8"))
                with target.open(encoding="utf-8", newline="") as stream:
                    rows = sum(1 for _ in csv.DictReader(stream))
                if rows != data["frames"]:
                    issues.append("帧索引数不匹配 " + str(relative))
    if total != manifest["bytes"]:
        issues.append("总大小不一致")
    if not seen:
        issues.append("导出清单为空")
    for msg in issues:
        print(msg, file=sys.stderr)
    print(f"{len(seen)} 个条目，{total} 字节，{videos} 段视频，{len(issues)} 项异常")
    return int(bool(issues))

if __name__ == "__main__":
    arg = argparse.ArgumentParser(description="检查从手机复制的沿途采集目录")
    arg.add_argument("folder", type=pathlib.Path)
    arg.add_argument("--decode", action="store_true", help="额外用 FFmpeg 解码首帧")
    args = arg.parse_args()
    if args.decode and not shutil.which("ffmpeg"):
        arg.error("本机未找到 ffmpeg")
    try:
        sys.exit(check(args.folder, args.decode))
    except (OSError, ValueError, KeyError, TypeError) as exc:
        sys.exit("无法校验导出目录 " + str(exc))

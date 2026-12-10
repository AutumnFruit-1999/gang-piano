import hashlib
import json
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.packer import (
    build_full_pack,
    build_manifest,
    build_patch_pack,
    make_file_entry,
)


def test_文件条目带正确哈希和大小():
    data = b"hello musicxml"
    entry = make_file_entry("scores/a.musicxml", data)
    assert entry["path"] == "scores/a.musicxml"
    assert entry["size"] == len(data)
    assert entry["sha256"] == hashlib.sha256(data).hexdigest()


def test_全量包清单自洽():
    files = {
        "catalog.json": b'{"scores":[]}',
        "scores/a.musicxml": b"<score-partwise/>",
    }
    pack = build_full_pack(
        library_id="test-lib",
        version_code=100,
        version_name="1.0.0",
        files=files,
        catalog_path="catalog.json",
    )
    assert pack["type"] == "full"
    assert pack["schemaVersion"] == 1
    assert pack["versionCode"] == 100
    assert pack["fileCount"] == 2
    assert pack["totalSize"] == sum(len(v) for v in files.values())
    assert [f["path"] for f in pack["files"]] == list(files.keys())


def test_累积增量包声明起始版本和删除项():
    patch_files = {"catalog.json": b'{"scores":[]}'}
    pack = build_patch_pack(
        library_id="test-lib",
        base_version_code=100,
        version_code=101,
        version_name="1.0.1",
        files=patch_files,
        deleted=[{"scoreId": "old", "paths": ["scores/old.musicxml"]}],
    )
    assert pack["type"] == "patch"
    assert pack["baseVersionCode"] == 100
    assert pack["versionCode"] == 101
    assert pack["deleted"][0]["scoreId"] == "old"


def test_manifest指向包且哈希正确():
    package_bytes = b"zip bytes here"
    manifest = build_manifest(
        library_id="test-lib",
        version_code=101,
        version_name="1.0.1",
        package_name="library_patch_100_101.zip",
        package_bytes=package_bytes,
        notes="改了一首",
    )
    assert manifest["latestVersionCode"] == 101
    assert manifest["package"] == "library_patch_100_101.zip"
    assert manifest["size"] == len(package_bytes)
    assert manifest["sha256"] == hashlib.sha256(package_bytes).hexdigest()


def test_版本必须递增():
    with pytest.raises(ValueError):
        build_patch_pack(
            library_id="test-lib",
            base_version_code=100,
            version_code=100,
            version_name="1.0.0",
            files={"catalog.json": b"{}"},
            deleted=[],
        )

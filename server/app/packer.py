"""按需求文档第 7 章生成 pack.json / manifest.json。

所有哈希与大小都从传入的字节算，调用方负责保证这些字节就是
score_files 表里记录的内容。
"""

import hashlib

SCHEMA_VERSION = 1


def sha256_of(data):
    return hashlib.sha256(data).hexdigest()


def make_file_entry(path, data, kind=None):
    if kind is None:
        kind = path.split("/")[0]
    return {
        "path": path,
        "sha256": sha256_of(data),
        "size": len(data),
        "kind": kind,
    }


def _base_manifest(library_id, version_code, version_name, files, **extra):
    entries = [make_file_entry(path, data) for path, data in files.items()]
    pack = {
        "schemaVersion": SCHEMA_VERSION,
        "libraryId": library_id,
        "type": "full",
        "versionCode": version_code,
        "versionName": version_name,
        "minAppVersionCode": 1,
        "totalSize": sum(len(data) for data in files.values()),
        "fileCount": len(entries),
        "catalogPath": "catalog.json",
        "files": entries,
    }
    pack.update(extra)
    return pack


def build_full_pack(library_id, version_code, version_name, files, catalog_path="catalog.json"):
    pack = _base_manifest(library_id, version_code, version_name, files)
    pack["catalogPath"] = catalog_path
    return pack


def build_patch_pack(
    library_id,
    base_version_code,
    version_code,
    version_name,
    files,
    deleted,
    notes="",
    score_id=None,
):
    if version_code <= base_version_code:
        raise ValueError("增量包目标版本必须高于起始版本")
    pack = _base_manifest(
        library_id,
        version_code,
        version_name,
        files,
        type="patch",
        baseVersionCode=base_version_code,
        deleted=deleted,
        notes=notes,
    )
    if score_id:
        pack["scoreId"] = score_id
    return pack


def build_manifest(
    library_id,
    version_code,
    version_name,
    package_name,
    package_bytes,
    notes="",
):
    return {
        "schemaVersion": SCHEMA_VERSION,
        "libraryId": library_id,
        "latestVersionCode": version_code,
        "latestVersionName": version_name,
        "package": package_name,
        "sha256": sha256_of(package_bytes),
        "size": len(package_bytes),
        "notes": notes,
    }

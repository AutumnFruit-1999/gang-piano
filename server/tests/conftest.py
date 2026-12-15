"""测试环境：所有后台数据指向临时目录，不污染真实曲库。"""

import os
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

_tmp = tempfile.mkdtemp(prefix="piano-backend-test-")
os.environ["PIANO_DB"] = str(Path(_tmp) / "piano.db")
os.environ["PIANO_DATA_DIR"] = str(Path(_tmp) / "data")

# 测试环境放宽速率限制
os.environ["LOGIN_MAX_ATTEMPTS"] = "9999"

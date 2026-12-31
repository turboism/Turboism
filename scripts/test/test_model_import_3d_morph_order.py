#!/usr/bin/env python3
"""Tests for 3D model import morph order protocol."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from model_import_3d_morph_order_tests.common import (
    CHECKS as CHECKS,
)
from model_import_3d_morph_order_tests.common import (
    FH as FH,
)
from model_import_3d_morph_order_tests.common import (
    FM as FM,
)
from model_import_3d_morph_order_tests.common import (
    FN as FN,
)
from model_import_3d_morph_order_tests.common import (
    FQ as FQ,
)
from model_import_3d_morph_order_tests.common import (
    FQ2 as FQ2,
)
from model_import_3d_morph_order_tests.common import (
    PARAM_IDS as PARAM_IDS,
)
from model_import_3d_morph_order_tests.common import (
    REJECTS as REJECTS,
)
from model_import_3d_morph_order_tests.common import (
    SAMPLES as SAMPLES,
)
from model_import_3d_morph_order_tests.common import (
    B as B,
)
from model_import_3d_morph_order_tests.common import (
    V as V,
)
from model_import_3d_morph_order_tests.common import (
    attach as attach,
)
from model_import_3d_morph_order_tests.common import (
    canonical_bank as canonical_bank,
)
from model_import_3d_morph_order_tests.common import (
    change_history as change_history,
)
from model_import_3d_morph_order_tests.common import (
    copy as copy,
)
from model_import_3d_morph_order_tests.common import (
    history_of as history_of,
)
from model_import_3d_morph_order_tests.common import (
    json as json,
)
from model_import_3d_morph_order_tests.common import (
    load_protocol as load_protocol,
)
from model_import_3d_morph_order_tests.protocol_cases import (
    MorphOrderProtocolTest as MorphOrderProtocolTest,
)

if __name__ == "__main__":
    unittest.main()

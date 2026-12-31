#!/usr/bin/env python3
"""Tests for 3D model import host validation protocol."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from model_import_3d_host_validation_tests.archive_cases import (
    ProtocolArchiveTest as ProtocolArchiveTest,
)
from model_import_3d_host_validation_tests.common import (
    BUILD as BUILD,
)
from model_import_3d_host_validation_tests.common import (
    HAS_PRESERVED_BUILD as HAS_PRESERVED_BUILD,
)
from model_import_3d_host_validation_tests.common import (
    PRESERVED_BUILD as PRESERVED_BUILD,
)
from model_import_3d_host_validation_tests.common import (
    PROBE as PROBE,
)
from model_import_3d_host_validation_tests.common import (
    ROOT as ROOT,
)
from model_import_3d_host_validation_tests.common import (
    VERIFY as VERIFY,
)
from model_import_3d_host_validation_tests.common import (
    _ordinary_fixture as _ordinary_fixture,
)
from model_import_3d_host_validation_tests.common import (
    _ordinary_json as _ordinary_json,
)
from model_import_3d_host_validation_tests.common import (
    argparse as argparse,
)
from model_import_3d_host_validation_tests.common import (
    copy as copy,
)
from model_import_3d_host_validation_tests.common import (
    fixture as fixture,
)
from model_import_3d_host_validation_tests.common import (
    hashlib as hashlib,
)
from model_import_3d_host_validation_tests.common import (
    importlib as importlib,
)
from model_import_3d_host_validation_tests.common import (
    io as io,
)
from model_import_3d_host_validation_tests.common import (
    json as json,
)
from model_import_3d_host_validation_tests.common import (
    load as load,
)
from model_import_3d_host_validation_tests.common import (
    lru_cache as lru_cache,
)
from model_import_3d_host_validation_tests.common import (
    ordinary_fixture as ordinary_fixture,
)
from model_import_3d_host_validation_tests.common import (
    os as os,
)
from model_import_3d_host_validation_tests.common import (
    patch as patch,
)
from model_import_3d_host_validation_tests.common import (
    pixel_entries as pixel_entries,
)
from model_import_3d_host_validation_tests.common import (
    shutil as shutil,
)
from model_import_3d_host_validation_tests.common import (
    subprocess as subprocess,
)
from model_import_3d_host_validation_tests.common import (
    tarfile as tarfile,
)
from model_import_3d_host_validation_tests.common import (
    tempfile as tempfile,
)
from model_import_3d_host_validation_tests.common import (
    zipfile as zipfile,
)
from model_import_3d_host_validation_tests.report_cases import (
    ProtocolReportTest as ProtocolReportTest,
)
from model_import_3d_host_validation_tests.wrapper_cases import (
    ProtocolWrapperTest as ProtocolWrapperTest,
)


def load_tests(loader, tests, pattern):
    # Discovery already collects these modules. Preserve the catalog's single-file entrypoint.
    if pattern is not None:
        return tests
    module = load(
        "mi3d_evaluation_tests", Path(__file__).with_name("test_model_import_3d_evaluation.py")
    )
    tests.addTests(loader.loadTestsFromTestCase(module.EvaluationProtocolTest))
    module = load("mi3d_order_tests", Path(__file__).with_name("test_model_import_3d_order.py"))
    tests.addTests(loader.loadTestsFromTestCase(module.OrderProtocolTest))
    module = load("mi3d_morph_tests", Path(__file__).with_name("test_model_import_3d_morph.py"))
    tests.addTests(loader.loadTestsFromTestCase(module.MorphProtocolTest))
    module = load(
        "mi3d_morph_order_tests", Path(__file__).with_name("test_model_import_3d_morph_order.py")
    )
    tests.addTests(loader.loadTestsFromTestCase(module.MorphOrderProtocolTest))
    module = load(
        "mi3d_image_binding_tests",
        Path(__file__).with_name("test_model_import_3d_image_binding.py"),
    )
    tests.addTests(loader.loadTestsFromTestCase(module.ImageBindingProtocolTest))
    module = load(
        "mi3d_shape_import_tests", Path(__file__).with_name("test_model_import_3d_shape_import.py")
    )
    tests.addTests(loader.loadTestsFromTestCase(module.ShapeImportProtocolTest))
    return tests


if __name__ == "__main__":
    unittest.main()

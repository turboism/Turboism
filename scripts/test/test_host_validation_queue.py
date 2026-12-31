#!/usr/bin/env python3
"""Queue contracts use private temporary roots and never launch Cubism."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from host_validation_queue_tests.common import (
    IsolatedBackend as IsolatedBackend,
)
from host_validation_queue_tests.common import (
    StoreFixture as StoreFixture,
)
from host_validation_queue_tests.common import (
    submit_process as submit_process,
)
from host_validation_queue_tests.common import (
    worker_process as worker_process,
)
from host_validation_queue_tests.core_queue_cases import (
    AdmissionTest as AdmissionTest,
)
from host_validation_queue_tests.core_queue_cases import (
    FinalVerdictRecoveryTest as FinalVerdictRecoveryTest,
)
from host_validation_queue_tests.core_queue_cases import (
    QueueStoreTest as QueueStoreTest,
)
from host_validation_queue_tests.core_queue_cases import (
    TransientLockTest as TransientLockTest,
)
from host_validation_queue_tests.core_queue_cases import (
    WorkerTest as WorkerTest,
)
from host_validation_queue_tests.orphan_disposition_cli_cases import (
    OrphanDispositionCliTest as OrphanDispositionCliTest,
)
from host_validation_queue_tests.orphan_disposition_core_cases import (
    OrphanDispositionCoreTest as OrphanDispositionCoreTest,
)
from host_validation_queue_tests.prepared_store_core_cases import (
    PreparedStoreCoreTest as PreparedStoreCoreTest,
)
from host_validation_queue_tests.prepared_store_snapshot_cases import (
    PreparedStoreSnapshotTest as PreparedStoreSnapshotTest,
)

if __name__ == "__main__":
    unittest.main()

"""Unit tests for scripts/test/check_markdown_links.py."""

from __future__ import annotations

import importlib.util
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
_SPEC = importlib.util.spec_from_file_location(
    "check_markdown_links", ROOT / "scripts/test/check_markdown_links.py"
)
assert _SPEC is not None and _SPEC.loader is not None
CHECK = importlib.util.module_from_spec(_SPEC)
_SPEC.loader.exec_module(CHECK)


class CheckMarkdownLinksTest(unittest.TestCase):
    def test_valid_relative_links_anchors_external_urls_and_code_are_accepted(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "docs" / "en").mkdir(parents=True)
            (root / "docs" / "images").mkdir(parents=True)
            (root / "docs" / "en" / "other.md").write_text("# Other\n", encoding="utf-8")
            (root / "docs" / "images" / "pic.png").write_bytes(b"PNG")
            (root / "plugins" / "sample").mkdir(parents=True)
            (root / "plugins" / "sample" / "README.md").write_text(
                "# Sample\n\nSee [guide](../../docs/en/other.md#section).\n",
                encoding="utf-8",
            )
            (root / "docs" / "en" / "index.md").write_text(
                """# Index

Valid [relative](other.md) and [anchored](other.md#top).
Valid image ![pic](../images/pic.png).
Nested [![pic](../images/pic.png)](other.md).
External [site](https://example.com/missing) and [mail](mailto:a@example.com).
Intra-page [jump](#index).
Inline code `[fake](does-not-exist.md)` is ignored.

```markdown
[fenced](also-missing.md)
![fenced-img](missing.png)
```

~~~markdown
[tilde-fenced](still-missing.md)
~~~

[ref-ok]: other.md
[ref-ext]: https://example.com/external
""",
                encoding="utf-8",
            )

            count, errors = CHECK.check_repo(root)
            self.assertEqual(count, 3)
            self.assertEqual(errors, [])

    def test_broken_relative_links_and_images_report_exact_file_and_line(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "docs" / "en").mkdir(parents=True)
            (root / "plugins" / "demo").mkdir(parents=True)
            (root / "docs" / "en" / "guide.md").write_text(
                """# Guide

Line 3 has [missing doc](../missing.md#anchor).
Line 4 has ![missing img](img/absent.png).

[broken-ref]: ../gone.md
""",
                encoding="utf-8",
            )
            (root / "plugins" / "demo" / "README_zh.md").write_text(
                "# 演示\n\n参阅 [不存在](../../artifacts/nope/README.md)。\n",
                encoding="utf-8",
            )

            count, errors = CHECK.check_repo(root)
            self.assertEqual(count, 2)
            self.assertEqual(
                errors,
                [
                    "docs/en/guide.md:3: broken relative link '../missing.md#anchor'",
                    "docs/en/guide.md:4: broken relative link 'img/absent.png'",
                    "docs/en/guide.md:6: broken relative link '../gone.md'",
                    "plugins/demo/README_zh.md:3: broken relative link '../../artifacts/nope/README.md'",
                ],
            )


if __name__ == "__main__":
    unittest.main()

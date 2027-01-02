"""AST code-quality rule rejecting hardcoded ``Path(__file__).parents[N]`` depth indexing."""

from __future__ import annotations

import ast
from pathlib import Path


def _is_file_path_expr(node: ast.AST, file_path_vars: set[str]) -> bool:
    """Return True if ``node`` derives directly from ``Path(__file__)``."""
    if isinstance(node, ast.Name) and node.id in file_path_vars:
        return True
    if isinstance(node, ast.Call):
        func = node.func
        if (
            (isinstance(func, ast.Name) and func.id == "Path")
            or (isinstance(func, ast.Attribute) and func.attr == "Path")
        ) and len(node.args) == 1:
            arg = node.args[0]
            if isinstance(arg, ast.Name) and arg.id == "__file__":
                return True
        if isinstance(func, ast.Attribute) and func.attr in ("resolve", "absolute"):
            return _is_file_path_expr(func.value, file_path_vars)
    return False


def _find_script_path_depth_violations(source: str, rel_path: str) -> list[str]:
    """Return AST violations for ``Path(__file__)[.resolve()].parents[N]`` in ``source``."""
    try:
        tree = ast.parse(source, filename=rel_path)
    except SyntaxError as exc:
        return [
            f"{rel_path}:{exc.lineno or 1}: syntax error while scanning script-path-depth: {exc.msg}"
        ]

    file_path_vars: set[str] = set()
    for node in ast.walk(tree):
        if isinstance(node, ast.Assign) and _is_file_path_expr(node.value, file_path_vars):
            for target in node.targets:
                if isinstance(target, ast.Name):
                    file_path_vars.add(target.id)
        elif (
            isinstance(node, ast.AnnAssign)
            and node.value is not None
            and isinstance(node.target, ast.Name)
            and _is_file_path_expr(node.value, file_path_vars)
        ):
            file_path_vars.add(node.target.id)

    violations: list[str] = []
    for node in ast.walk(tree):
        if not isinstance(node, ast.Subscript):
            continue
        val = node.value
        if not (isinstance(val, ast.Attribute) and val.attr == "parents"):
            continue
        if _is_file_path_expr(val.value, file_path_vars):
            violations.append(
                f"{rel_path}:{node.lineno}: hardcoded Path(__file__).parents[N] depth index is "
                "forbidden; use turboism_dev.paths.repo_root(__file__) / scripts_dir(__file__) "
                "or upward marker-file search instead"
            )
    return sorted(violations)


def check_script_path_depth(root: Path) -> list[str]:
    """Reject hardcoded ``Path(__file__)[.resolve()].parents[N]`` in non-test scripts."""
    scripts_root = root / "scripts"
    if not scripts_root.is_dir():
        return []
    violations: list[str] = []
    for path in sorted(scripts_root.rglob("*.py")):
        rel = path.relative_to(root)
        rel_parts = rel.parts
        if "__pycache__" in rel_parts:
            continue
        if len(rel_parts) >= 2 and rel_parts[1] == "test":
            continue
        try:
            source = path.read_text(encoding="utf-8")
        except OSError as exc:
            violations.append(f"{rel.as_posix()}: cannot read script: {exc}")
            continue
        violations.extend(_find_script_path_depth_violations(source, rel.as_posix()))
    return sorted(violations)

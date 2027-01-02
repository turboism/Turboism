"""Bytecode class/JAR model extraction and caching for Cubism symbol mapping."""

from __future__ import annotations

import hashlib
import pickle
import re
import sys
import zipfile
from collections import Counter
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

_SCRIPTS_PATH = next(
    (p for p in Path(__file__).resolve().parents if (p / "turboism_dev").is_dir()),
    None,
)
if _SCRIPTS_PATH is None:
    raise ValueError(f"no scripts/turboism_dev directory above {Path(__file__).resolve()}")
_SCRIPTS_DIR = str(_SCRIPTS_PATH)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
_DEV_DIR = str(Path(__file__).resolve().parent)
if _DEV_DIR not in sys.path:
    sys.path.insert(0, _DEV_DIR)

import cubism_reachability_clusters as rc  # noqa: E402  (cp/bytecode primitives)
from turboism_dev.paths import repo_root  # noqa: E402

ROOT = repo_root()
LIVE2D_PREFIX = "com/live2d/"
# Parsed models and pair maps cache under build/ (gitignored): /tmp proved
# lossy — it is a tmpfs here and a reboot wiped hours of map computation.
MODEL_CACHE_DIR = ROOT / "build/symbol-map-cache/models"
MAP_CACHE_DIR = ROOT / "build/symbol-map-cache/maps"

# Strings shared by more classes than this carry no anchor weight.
STRING_DF_CAP = 32

# Obfuscated leaves are short lowercase tokens or single uppercase letters
# (ProGuard emits both: "bf", "ab", but also "X", "V", "Q"); real class names
# are longer or mixed-case ("CECubismEditorApp", "ACUndoable", "Map").
_OBF_SIMPLE = re.compile(r"^(?:[a-z]{1,3}|[A-Z])\d*$")
_OBF_MEMBER = re.compile(r"^[a-z]{1,2}\d*$")
_TYPE_TOKEN = re.compile(r"L([^;]+);")


def _simple_name(internal: str) -> str:
    return internal.rsplit("/", 1)[-1]


def _leaf_name(internal: str) -> str:
    return _simple_name(internal).rsplit("$", 1)[-1]


def is_obfuscated_class(internal: str) -> bool:
    """Heuristic: every package/leaf segment is a short lowercase token."""
    if "[" in internal:
        return False
    leaf = _leaf_name(internal)
    if leaf in ("<init>", "<clinit>"):
        return False
    return bool(_OBF_SIMPLE.match(leaf))


def is_obfuscated_member(name: str) -> bool:
    """Return whether is obfuscated member."""
    return bool(_OBF_MEMBER.match(name))


def _desc_tokens(desc: str) -> list[str]:
    return _TYPE_TOKEN.findall(desc or "")


@dataclass
class MethodInfo:
    """Method info representation."""

    name: str
    desc: str
    access: int
    code_sha: bytes | None
    opsig: bytes
    invokes: tuple
    fieldrefs: tuple
    classrefs: tuple


@dataclass
class FieldInfo:
    """Field info representation."""

    name: str
    desc: str
    access: int
    const: bytes | None


@dataclass
class ClassInfo:
    """Class info representation."""

    name: str
    access: int
    super_name: str | None
    interfaces: tuple
    outer: str | None
    methods: dict = field(default_factory=dict)  # (name, desc) -> MethodInfo
    fields: dict = field(default_factory=dict)  # (name, desc) -> FieldInfo
    strings: frozenset = frozenset()
    # Index-time precomputations (filled by _index_model).
    shapes: frozenset = frozenset()  # wildcard member-shape signature
    tok_members: tuple = ()  # (kind, acc, desc) with live2d tokens
    anc: frozenset = frozenset()  # super + outer + interfaces
    nei: tuple = ()  # referenced owner names (multiset)
    str_w: float = 0.0  # sum of 1/df over strings
    shape_hash: bytes = b""


@dataclass
class JarModel:
    """Jar model representation."""

    version: str
    classes: dict = field(default_factory=dict)  # name -> ClassInfo
    string_df: Counter = field(default_factory=Counter)
    shape_buckets: dict = field(default_factory=dict)  # shape-hash -> [name]
    callers: dict = field(default_factory=dict)  # referenced -> {referrers}
    subclasses: dict = field(default_factory=dict)  # ancestor -> {descendants}


def _scan_code(cp, code: bytes):
    """One pass over bytecode: opcode signature plus invoke/field/class edges."""
    ops = bytearray()
    inv, fld, cls = [], [], []
    i, n = 0, len(code)
    while i < n:
        op = code[i]
        ops.append(op)
        i += 1
        if op == 0xAA:  # tableswitch
            i += (4 - (i % 4)) % 4
            if i + 12 > n:
                break
            lo, hi = rc.u4(code, i + 4), rc.u4(code, i + 8)
            i += 12 + 4 * max(0, hi - lo + 1)
            continue
        if op == 0xAB:  # lookupswitch
            i += (4 - (i % 4)) % 4
            if i + 8 > n:
                break
            i += 8 + 8 * rc.u4(code, i + 4)
            continue
        if op == 0xC4:  # wide
            i += 6 if code[i] == 0x84 else 2
            continue
        ldc_len = rc.LDC_OPS.get(op)
        if ldc_len:
            idx = code[i] if ldc_len == 1 else rc.u2(code, i)
            cn = rc.cp_cname(cp, idx)
            if cn and cn.startswith(LIVE2D_PREFIX):
                cls.append(cn)
            i += ldc_len
            continue
        if op in rc.REF_OPS:
            idx = rc.u2(code, i)
            m = rc.cp_member(cp, idx)
            if m:
                owner, name, desc = m
                if owner and owner.startswith(LIVE2D_PREFIX):
                    if op in (0xB2, 0xB3, 0xB4, 0xB5):
                        fld.append((owner, name, desc))
                    elif op in (0xB6, 0xB7, 0xB8, 0xB9, 0xBA):
                        inv.append((owner, name, desc, op))
                    else:
                        cls.append(owner)
            elif op in (0xBB, 0xBD, 0xC0, 0xC1, 0xC5):
                cn = rc.cp_cname(cp, idx)
                if cn and cn.startswith(LIVE2D_PREFIX):
                    cls.append(cn)
            i += rc.OPLEN[op]
            continue
        i += rc.OPLEN[op]
    return bytes(ops), tuple(inv), tuple(fld), tuple(cls)


def parse_class(data: bytes, fallback_name: str) -> ClassInfo:
    """Richer per-class record than cubism_reachability_clusters.parse_class:
    keeps access flags, string constants, InnerClasses outer and opcode sigs."""
    if data[:4] != b"\xca\xfe\xba\xbe":
        raise rc.BadClass()
    cp_count = rc.u2(data, 8)
    cp: list[tuple[Any, ...] | None] = [None] * cp_count
    str_idx: list[int] = []
    i = 10
    idx = 1
    while idx < cp_count:
        tag = data[i]
        i += 1
        if tag == 1:
            ln = rc.u2(data, i)
            cp[idx] = ("utf8", data[i + 2 : i + 2 + ln])
            i += 2 + ln
        elif tag == 7:
            cp[idx] = ("class", rc.u2(data, i))
            i += 2
        elif tag == 8:
            cp[idx] = ("str", rc.u2(data, i))
            str_idx.append(idx)
            i += 2
        elif tag in (9, 10, 11):
            cp[idx] = ("member", rc.u2(data, i), rc.u2(data, i + 2))
            i += 4
        elif tag == 12:
            cp[idx] = ("nat", rc.u2(data, i), rc.u2(data, i + 2))
            i += 4
        elif tag == 15:
            cp[idx] = ("mh", rc.u2(data, i + 1))
            i += 3
        elif tag == 16:
            i += 2
        elif tag in (3, 4, 17, 18):
            i += 4
        elif tag in (19, 20):
            i += 2
        elif tag in (5, 6):
            i += 8
            idx += 1
        else:
            raise rc.BadClass()
        idx += 1
    strings = frozenset(
        s
        for e in (cp[k] for k in str_idx)
        if e and (s := rc.cp_utf(cp, e[1])) is not None and len(s) >= 3
    )
    access = rc.u2(data, i)
    this_name = rc.cp_cname(cp, rc.u2(data, i + 2)) or fallback_name
    sup = rc.cp_cname(cp, rc.u2(data, i + 4))
    i += 6
    ifc = rc.u2(data, i)
    i += 2
    ifs = tuple(filter(None, (rc.cp_cname(cp, rc.u2(data, i + 2 * k)) for k in range(ifc))))
    i += 2 * ifc

    fields: dict = {}
    fc = rc.u2(data, i)
    i += 2
    for _ in range(fc):
        faccess = rc.u2(data, i)
        fn, fd = rc.cp_utf(cp, rc.u2(data, i + 2)), rc.cp_utf(cp, rc.u2(data, i + 4))
        i += 6
        ac = rc.u2(data, i)
        i += 2
        const = None
        for _ in range(ac):
            an = rc.cp_utf(cp, rc.u2(data, i))
            i += 2
            ln = rc.u4(data, i)
            i += 4
            if an == "ConstantValue":
                ce = cp[rc.u2(data, i)]
                if ce and ce[0] == "utf8":
                    const = ce[1]
                elif ce and ce[0] == "str":
                    const = cp[ce[1]][1] if cp[ce[1]] else None
                else:
                    const = data[i : i + ln]
            i += ln
        if fn is not None:
            fields[(fn, fd)] = FieldInfo(fn, fd or "", faccess, const)
    methods: dict = {}
    mc = rc.u2(data, i)
    i += 2
    for _ in range(mc):
        maccess = rc.u2(data, i)
        mn, md = rc.cp_utf(cp, rc.u2(data, i + 2)), rc.cp_utf(cp, rc.u2(data, i + 4))
        i += 6
        ac = rc.u2(data, i)
        i += 2
        code = None
        for _ in range(ac):
            an = rc.cp_utf(cp, rc.u2(data, i))
            i += 2
            ln = rc.u4(data, i)
            i += 4
            if an == "Code":
                cl = rc.u4(data, i + 4)
                code = data[i + 8 : i + 8 + cl]
            i += ln
        if mn is not None:
            if code is not None:
                opsig, inv, fld, cls = _scan_code(cp, code)
                code_sha = hashlib.sha256(code).digest()
            else:
                opsig, inv, fld, cls = b"", (), (), ()
                code_sha = None
            methods[(mn, md)] = MethodInfo(mn, md or "", maccess, code_sha, opsig, inv, fld, cls)
    outer = None
    ac = rc.u2(data, i)
    i += 2
    for _ in range(ac):
        an = rc.cp_utf(cp, rc.u2(data, i))
        i += 2
        ln = rc.u4(data, i)
        i += 4
        if an == "InnerClasses" and ln >= 2:
            nic = rc.u2(data, i)
            for k in range(nic):
                base = i + 2 + k * 8
                inner = rc.cp_cname(cp, rc.u2(data, base))
                if inner == this_name:
                    outer = rc.cp_cname(cp, rc.u2(data, base + 2))
        i += ln
    return ClassInfo(this_name, access, sup, ifs, outer, methods, fields, strings)


def build_model(version: str, ref: Path) -> JarModel:
    """Parse every Live2D-shipped jar of one version into a JarModel."""
    model = JarModel(version)
    for jar in sorted((ref / version).glob("Live2D*.jar")):
        with zipfile.ZipFile(jar) as zf:
            for info in zf.infolist():
                if not info.filename.endswith(".class"):
                    continue
                name = info.filename[: -len(".class")]
                if not name.startswith(LIVE2D_PREFIX) or name in model.classes:
                    continue
                try:
                    model.classes[name] = parse_class(zf.read(info.filename), name)
                except Exception:
                    pass
    _index_model(model)
    return model


def _shape_desc(desc: str) -> str:
    """Descriptor with every Live2D type token wildcarded (pre-map shape)."""
    return _TYPE_TOKEN.sub(
        lambda m: "L?;" if m.group(1).startswith(LIVE2D_PREFIX) else m.group(0),
        desc or "",
    )


def _index_model(model: JarModel) -> None:
    for info in model.classes.values():
        shapes: set[tuple[Any, ...]] = set()
        toks = []
        for (n, d), m in info.methods.items():
            if _TYPE_TOKEN.search(d or "") and any(
                t.startswith(LIVE2D_PREFIX) for t in _desc_tokens(d)
            ):
                toks.append(("m", m.access & 0x1107, d))
            else:
                shapes.add(("m", m.access & 0x1107, d))
            if not is_obfuscated_member(n):
                shapes.add(("mn", n))
        for (n, d), f in info.fields.items():
            if any(t.startswith(LIVE2D_PREFIX) for t in _desc_tokens(d)):
                toks.append(("f", f.access & 0x1107, d))
            else:
                shapes.add(("f", f.access & 0x1107, d))
            if not is_obfuscated_member(n):
                shapes.add(("fn", n))
            if f.const:
                shapes.add(("fc", _shape_desc(d), f.const[:64]))
        info.shapes = frozenset(shapes)
        info.tok_members = tuple(toks)
        info.anc = frozenset(x for x in (info.super_name, info.outer, *info.interfaces) if x)
        nei: Counter[str] = Counter()
        for m in info.methods.values():
            for o, _n, _d, _op in m.invokes:
                nei[o] += 1
            for o, _n, _d in m.fieldrefs:
                nei[o] += 1
            for o in m.classrefs:
                nei[o] += 1
        info.nei = tuple(nei.items())
        for s in info.strings:
            model.string_df[s] = min(model.string_df[s] + 1, STRING_DF_CAP + 1)
        for anc in info.anc:
            model.subclasses.setdefault(anc, set()).add(info.name)
        for o in nei:
            model.callers.setdefault(o, set()).add(info.name)
    # Second pass once string_df is final: weights, shape buckets.
    for name, info in model.classes.items():
        info.str_w = sum(1.0 / model.string_df[s] for s in info.strings)
        info.shape_hash = hashlib.sha256(
            b"\0".join(sorted(repr(x).encode() for x in info.shapes))
            + b"\xff"
            + b"\0".join(sorted(repr(x).encode() for x in info.tok_members))
        ).digest()
        model.shape_buckets.setdefault(info.shape_hash, []).append(name)


def cubism_ref_dir() -> Path:
    """Handle cubism ref dir."""
    return rc.cubism_ref_dir()


def _model_cache_key(version: str, ref: Path) -> str:
    h = hashlib.sha256(version.encode())
    for jar in sorted((ref / version).glob("Live2D*.jar")):
        h.update(jar.name.encode())
        h.update(hashlib.sha256(jar.read_bytes()).digest())
    return h.hexdigest()[:24]


_MODELS: dict[str, JarModel] = {}


def load_model(version: str, ref: Path | None = None) -> JarModel:
    """Load model."""
    if version in _MODELS:
        return _MODELS[version]
    ref = ref or cubism_ref_dir()
    MODEL_CACHE_DIR.mkdir(parents=True, exist_ok=True)
    cache = MODEL_CACHE_DIR / f"{version}-{_model_cache_key(version, ref)}.pkl"
    model = None
    if cache.exists():
        try:
            model = pickle.loads(cache.read_bytes())
        except Exception:
            model = None
    if model is None:
        model = build_model(version, ref)
        try:
            cache.write_bytes(pickle.dumps(model, protocol=4))
        except OSError:
            pass
    _MODELS[version] = model
    return model

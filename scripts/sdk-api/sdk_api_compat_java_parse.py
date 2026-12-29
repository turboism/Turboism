"""Java SDK surface snapshot parser and annotation metadata decoders."""

from __future__ import annotations

import urllib.parse
from typing import Any

from sdk_api_compat_java_models import (
    CUBISM_EDITOR_DESCRIPTOR,
    DEPRECATED_DESCRIPTOR,
    RETENTION_DESCRIPTOR,
    RETENTION_POLICY_RANK,
    TARGET_DESCRIPTOR,
    VISIBILITY_RANK,
    CubismEditorInfo,
    DeprecatedInfo,
    JavaApiSurface,
    JavaClassRecord,
    JavaFieldRecord,
    JavaMethodRecord,
    JavaRecordComponentRecord,
)

def _visibility_of(flags: frozenset[str]) -> str:
    for level in ("public", "protected", "private"):
        if level in flags:
            return level
    return "package"


def decode_encoded_list(raw: str) -> tuple[str, ...]:
    """Decode ``list:<count>:[<len>:<item>,...]`` produced by ``sdk_api_baseline_common.encode_list``."""
    if not raw.startswith("list:"):
        raise ValueError(f"Malformed encoded list: {raw!r}")
    rest = raw[len("list:") :]
    count_str, sep, body = rest.partition(":")
    if not sep or not body.startswith("[") or not body.endswith("]"):
        raise ValueError(f"Malformed encoded list: {raw!r}")
    expected_count = int(count_str)
    inner = body[1:-1]
    if expected_count == 0:
        if inner:
            raise ValueError(f"Non-empty body for zero-length encoded list: {raw!r}")
        return ()
    items: list[str] = []
    pos = 0
    total = len(inner)
    while pos < total:
        colon = inner.index(":", pos)
        length = int(inner[pos:colon])
        start = colon + 1
        end = start + length
        items.append(inner[start:end])
        pos = end
        if pos < total:
            if inner[pos] != ",":
                raise ValueError(f"Expected ',' at offset {pos} in encoded list: {raw!r}")
            pos += 1
    if len(items) != expected_count:
        raise ValueError(
            f"Encoded list count mismatch: expected {expected_count}, got {len(items)}"
        )
    return tuple(items)


def _parse_kv(parts: list[str]) -> tuple[dict[str, str], list[str]]:
    kv: dict[str, str] = {}
    extras: list[str] = []
    for part in parts:
        if "=" in part:
            key, val = part.split("=", 1)
            kv[key] = val
        else:
            extras.append(part)
    return kv, extras


def _parse_flags(raw: str) -> frozenset[str]:
    if not raw or raw == "package":
        return frozenset()
    return frozenset(flag for flag in raw.split(",") if flag)


def parse_java_surface(text: str) -> JavaApiSurface:
    """Parse canonical Java SDK surface text into a structured ``JavaApiSurface``."""
    classes: dict[str, JavaClassRecord] = {}
    fields: dict[tuple[str, str], JavaFieldRecord] = {}
    methods: dict[tuple[str, str, str], JavaMethodRecord] = {}
    record_components: dict[tuple[str, str], JavaRecordComponentRecord] = {}

    for raw_line in text.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        parts = line.split("\t")
        kind = parts[0]
        if kind in ("sdk-api-schema", "sdk-api-generator", "package"):
            continue
        kv, extras = _parse_kv(parts[1:])
        if kind == "class":
            cls = JavaClassRecord(
                name=kv["name"],
                flags=_parse_flags(kv.get("flags", "")),
                super_name=kv.get("super", "-"),
                interfaces=decode_encoded_list(kv["interfaces"]) if "interfaces" in kv else (),
                signature=kv.get("signature", "-"),
                permitted=decode_encoded_list(kv["permitted"]) if "permitted" in kv else (),
                annotations=kv.get("annotations", ""),
            )
            classes[cls.name] = cls
        elif kind == "field":
            fld = JavaFieldRecord(
                owner=kv["owner"],
                name=kv["name"],
                descriptor=kv["descriptor"],
                flags=_parse_flags(kv.get("flags", "")),
                signature=kv.get("signature", "-"),
                constant=kv.get("constant", "none"),
                enum_ordinal=kv.get("enum-ordinal", "-"),
                annotations=kv.get("annotations", ""),
            )
            fields[(fld.owner, fld.name)] = fld
        elif kind == "method":
            ann_default = next(
                (item for item in extras if item.startswith("annotation-default:")),
                "annotation-default:none",
            )
            meth = JavaMethodRecord(
                owner=kv["owner"],
                name=kv["name"],
                descriptor=kv["descriptor"],
                flags=_parse_flags(kv.get("flags", "")),
                signature=kv.get("signature", "-"),
                throws=decode_encoded_list(kv["throws"]) if "throws" in kv else (),
                parameters=kv.get("parameters", ""),
                annotations=kv.get("annotations", ""),
                parameter_annotations=kv.get("parameter-annotations", ""),
                annotation_default=ann_default,
            )
            methods[(meth.owner, meth.name, meth.descriptor)] = meth
        elif kind == "record-component":
            comp = JavaRecordComponentRecord(
                owner=kv["owner"],
                name=kv["name"],
                descriptor=kv["descriptor"],
                signature=kv.get("signature", "-"),
                index=int(kv.get("index", "0")),
                annotations=kv.get("annotations", ""),
            )
            record_components[(comp.owner, comp.name)] = comp

    return JavaApiSurface(
        classes=classes,
        fields=fields,
        methods=methods,
        record_components=record_components,
    )


def decode_encoded_string(raw: str) -> str:
    """Decode ``string:<units>:<XXXX>-...`` produced by ``sdk_api_baseline_common.encode_string``."""
    if not raw.startswith("string:"):
        raise ValueError(f"Malformed encoded string: {raw!r}")
    rest = raw[len("string:") :]
    count_str, sep, body = rest.partition(":")
    if not sep:
        raise ValueError(f"Malformed encoded string: {raw!r}")
    expected_count = int(count_str)
    if expected_count == 0:
        if body:
            raise ValueError(f"Non-empty body for zero-length encoded string: {raw!r}")
        return ""
    units = [int(part, 16) for part in body.split("-")]
    if len(units) != expected_count:
        raise ValueError(
            f"Encoded string length mismatch: expected {expected_count}, got {len(units)}"
        )
    raw_bytes = b"".join(unit.to_bytes(2, "big") for unit in units)
    return raw_bytes.decode("utf-16-be", "surrogatepass")


def parse_deprecated_annotation(raw_annotations: str) -> DeprecatedInfo | None:
    """Extract ``@Deprecated`` metadata from a canonical ``annotations=`` field, or ``None``."""
    if not raw_annotations or not raw_annotations.startswith("list:"):
        return None
    for entry in decode_encoded_list(raw_annotations):
        _vis, sep, rest = entry.partition(":annotation:")
        if not sep:
            continue
        desc_len_str, sep2, after_len = rest.partition(":")
        if not sep2:
            continue
        desc_len = int(desc_len_str)
        descriptor = after_len[:desc_len]
        if descriptor != DEPRECATED_DESCRIPTOR:
            continue
        pairs_raw = after_len[desc_len + 1 :]
        since = ""
        for_removal = False
        for pair in decode_encoded_list(pairs_raw):
            enc_name, eq, enc_val = pair.partition("=")
            if not eq:
                continue
            attr_name = decode_encoded_string(enc_name)
            if attr_name == "since" and enc_val.startswith("string:"):
                since = decode_encoded_string(enc_val)
            elif attr_name == "forRemoval":
                for_removal = enc_val == "boolean:true"
        return DeprecatedInfo(since=since, for_removal=for_removal)
    return None


def _decode_encoded_enum_constant(raw: str) -> str | None:
    if not raw.startswith("enum:"):
        return None
    rest = raw[len("enum:") :]
    desc_len_str, sep, after_len = rest.partition(":")
    if not sep:
        return None
    desc_len = int(desc_len_str)
    value_raw = after_len[desc_len + 1 :]
    if not value_raw.startswith("string:"):
        return None
    return decode_encoded_string(value_raw)


def parse_target_annotation(raw_annotations: str) -> frozenset[str] | None:
    """Extract ``@Target`` ElementType names from canonical ``annotations=``, or ``None`` if absent."""
    if not raw_annotations or not raw_annotations.startswith("list:"):
        return None
    for entry in decode_encoded_list(raw_annotations):
        _vis, sep, rest = entry.partition(":annotation:")
        if not sep:
            continue
        desc_len_str, sep2, after_len = rest.partition(":")
        if not sep2:
            continue
        desc_len = int(desc_len_str)
        descriptor = after_len[:desc_len]
        if descriptor != TARGET_DESCRIPTOR:
            continue
        pairs_raw = after_len[desc_len + 1 :]
        targets: set[str] = set()
        for pair in decode_encoded_list(pairs_raw):
            enc_name, eq, enc_val = pair.partition("=")
            if not eq:
                continue
            attr_name = decode_encoded_string(enc_name)
            if attr_name == "value" and enc_val.startswith("array:"):
                for item in decode_encoded_list(enc_val[len("array:") :]):
                    const_name = _decode_encoded_enum_constant(item)
                    if const_name is not None:
                        targets.add(const_name)
        return frozenset(targets)
    return None


def parse_retention_policy_annotation(raw_annotations: str) -> str:
    """Extract ``@Retention`` policy name from canonical ``annotations=`` (defaults to ``'CLASS'``)."""
    if not raw_annotations or not raw_annotations.startswith("list:"):
        return "CLASS"
    for entry in decode_encoded_list(raw_annotations):
        _vis, sep, rest = entry.partition(":annotation:")
        if not sep:
            continue
        desc_len_str, sep2, after_len = rest.partition(":")
        if not sep2:
            continue
        desc_len = int(desc_len_str)
        descriptor = after_len[:desc_len]
        if descriptor != RETENTION_DESCRIPTOR:
            continue
        pairs_raw = after_len[desc_len + 1 :]
        for pair in decode_encoded_list(pairs_raw):
            enc_name, eq, enc_val = pair.partition("=")
            if not eq:
                continue
            attr_name = decode_encoded_string(enc_name)
            if attr_name == "value":
                const_name = _decode_encoded_enum_constant(enc_val)
                if const_name in RETENTION_POLICY_RANK:
                    return const_name
        return "CLASS"
    return "CLASS"


def _format_annotation_default(raw: str) -> str:
    value = (
        raw[len("annotation-default:value:") :]
        if raw.startswith("annotation-default:value:")
        else raw
    )
    if value.startswith("string:"):
        try:
            return repr(decode_encoded_string(value))
        except ValueError:
            return value
    if value.startswith("enum:"):
        const_name = _decode_encoded_enum_constant(value)
        if const_name is not None:
            rest = value[len("enum:") :]
            desc_len_str, sep, after_len = rest.partition(":")
            if sep:
                desc = after_len[: int(desc_len_str)]
                simple_type = desc.strip("L;").rsplit("/", 1)[-1]
                return f"{simple_type}.{const_name}"
            return const_name
    return value


def _decode_encoded_string_array(raw: str) -> tuple[str, ...]:
    if not raw.startswith("array:"):
        return ()
    items = decode_encoded_list(raw[len("array:") :])
    return tuple(decode_encoded_string(item) for item in items if item.startswith("string:"))


def parse_cubism_editor_annotation(raw_annotations: str) -> CubismEditorInfo | None:
    """Extract ``@CubismEditor`` metadata from a canonical ``annotations=`` field, or ``None``."""
    if not raw_annotations or not raw_annotations.startswith("list:"):
        return None
    for entry in decode_encoded_list(raw_annotations):
        _vis, sep, rest = entry.partition(":annotation:")
        if not sep:
            continue
        desc_len_str, sep2, after_len = rest.partition(":")
        if not sep2:
            continue
        desc_len = int(desc_len_str)
        descriptor = after_len[:desc_len]
        if descriptor != CUBISM_EDITOR_DESCRIPTOR:
            continue
        pairs_raw = after_len[desc_len + 1 :]
        value: tuple[str, ...] = ()
        from_version = ""
        to_version = ""
        exclude: tuple[str, ...] = ()
        for pair in decode_encoded_list(pairs_raw):
            enc_name, eq, enc_val = pair.partition("=")
            if not eq:
                continue
            attr_name = decode_encoded_string(enc_name)
            if attr_name == "from" and enc_val.startswith("string:"):
                from_version = decode_encoded_string(enc_val)
            elif attr_name == "to" and enc_val.startswith("string:"):
                to_version = decode_encoded_string(enc_val)
            elif attr_name == "value" and enc_val.startswith("array:"):
                value = _decode_encoded_string_array(enc_val)
            elif attr_name == "exclude" and enc_val.startswith("array:"):
                exclude = _decode_encoded_string_array(enc_val)
        return CubismEditorInfo(
            value=value,
            from_version=from_version,
            to_version=to_version,
            exclude=exclude,
        )
    return None

"""Generate missing Android strings with Google Cloud Translation Basic (v2)."""

import argparse
from collections import Counter
from copy import deepcopy
from html import unescape
import json
import os
from pathlib import Path
import re
from tempfile import NamedTemporaryFile
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen
from xml.etree import ElementTree as ET
from xml.sax.saxutils import escape


RES_DIR = Path(__file__).resolve().parents[1] / "app" / "src" / "main" / "res"
# Keep the Android locale codes aligned with AppLanguage.
LOCALES = ("en", "fr", "ja", "ko", "pt", "ru", "zh", "es", "th", "de", "it", "hi", "ar")
ENDPOINT = "https://translation.googleapis.com/language/translate/v2"
BATCH_SIZE = 20
FORMAT_TOKEN = re.compile(r"%(?:%|n|(?:\d+\$)?[-#+ 0,(<]*\d*(?:\.\d+)?(?:[tT][a-zA-Z]|[bBhHsScCdoxXeEfgGaA]))")
PROTECTED = re.compile(rf'{FORMAT_TOKEN.pattern}|\\(?:u[0-9a-fA-F]{{4}}|[^\'"])|\bHueTaste\b')
MARKER = re.compile(r"HUETASTEKEEP\d+END")
INLINE_TAGS = {"b", "i", "u"}


def read_resources(path):
    parser = ET.XMLParser(target=ET.TreeBuilder(insert_comments=True))
    root = ET.parse(path, parser=parser).getroot()
    if root.tag != "resources":
        raise ValueError(f"{path} must have a <resources> root")
    return root


def prepare(entry):
    tokens = {}

    def protect(value):
        # Give each occurrence a marker, including adjacent tokens such as %1$d%%.
        marker = f"HUETASTEKEEP{len(tokens)}END"
        tokens[marker] = value
        return marker

    def plain_text(value):
        text = PROTECTED.sub(lambda match: protect(match[0]), value or "")
        return text.replace(r'\"', '"').replace(r"\'", "'")

    def styled_text(element):
        text = plain_text(element.text)
        for child in element:
            if child.tag not in INLINE_TAGS or child.attrib:
                raise ValueError(f"{entry.get('name')}: unsupported inline XML markup")
            text += protect(f"<{child.tag}>") + styled_text(child) + protect(f"</{child.tag}>")
            text += plain_text(child.tail)
        return text

    return styled_text(entry), tokens


def restore(entry, value, tokens):
    name = entry.attrib["name"]
    value = unescape(value).strip()
    if not value or Counter(MARKER.findall(value)) != Counter(tokens.keys()):
        raise ValueError(f"{name}: translation lost or changed a protected token")

    # AAPT processes backslashes, quotes and leading resource-reference characters.
    value = value.replace("\\", r"\\").replace('"', r'\"').replace("'", r"\'")
    if value.startswith(("@", "?")):
        value = "\\" + value
    # Escape translated text before reinserting the original inline tags and format tokens.
    def original_token(match):
        token = tokens[match[0]]
        return token if token.startswith("<") else escape(token)

    markup = MARKER.sub(original_token, escape(value))
    try:
        localized = ET.fromstring(f"<string>{markup}</string>")
    except ET.ParseError:
        raise ValueError(f"{name}: translation broke inline markup") from None

    if [node.tag for node in entry.iter()] != [node.tag for node in localized.iter()]:
        raise ValueError(f"{name}: translation changed inline markup")
    if entry.get("formatted") != "false":
        source = "".join(entry.itertext())
        value = "".join(localized.itertext())
        before = FORMAT_TOKEN.findall(source)
        after = FORMAT_TOKEN.findall(value)
        # Indexed placeholders can move across a sentence. Implicit ones must retain their order.
        before_implicit = [item for item in before if "$" not in item and item not in ("%%", "%n")]
        after_implicit = [item for item in after if "$" not in item and item not in ("%%", "%n")]
        if Counter(before) != Counter(after) or before_implicit != after_implicit:
            raise ValueError(f"{name}: translation changed Android format specifiers")
        if before and FORMAT_TOKEN.sub("", value).count("%") != FORMAT_TOKEN.sub("", source).count("%"):
            raise ValueError(f"{name}: translation changed literal percent signs in a format string")
    return localized


def request_translations(texts, locale, api_key):
    body = {"q": texts, "source": "vi", "target": {"zh": "zh-CN"}.get(locale, locale), "format": "text"}
    request = Request(
        ENDPOINT,
        data=json.dumps(body, ensure_ascii=False).encode("utf-8"),
        headers={"Content-Type": "application/json", "X-Goog-Api-Key": api_key},
    )
    try:
        with urlopen(request, timeout=45) as response:
            results = json.load(response)["data"]["translations"]
        if not isinstance(results, list) or len(results) != len(texts):
            raise ValueError("unexpected number of translations")
        translations = [result["translatedText"] for result in results]
        if not all(isinstance(value, str) for value in translations):
            raise ValueError("unexpected translation value")
        return translations
    except HTTPError as error:
        raise ValueError(f"Cloud Translation returned HTTP {error.code}") from None
    except (URLError, TimeoutError):
        raise ValueError("could not reach Cloud Translation") from None
    except (KeyError, TypeError, ValueError):
        raise ValueError("invalid response from Cloud Translation") from None


def populate(root, missing, locale, api_key):
    values = {}
    pending = {}
    for entry in missing:
        name = entry.attrib["name"]
        prepared, tokens = prepare(entry)
        if prepared.startswith(("@", "?")) or not any(char.isalpha() for char in MARKER.sub("", prepared)):
            values[name] = deepcopy(entry)
            continue
        pending.setdefault(prepared, []).append((entry, tokens))

    texts = list(pending)
    for start in range(0, len(texts), BATCH_SIZE):
        batch = texts[start : start + BATCH_SIZE]
        for prepared, translated in zip(batch, request_translations(batch, locale, api_key), strict=True):
            for entry, tokens in pending[prepared]:
                name = entry.attrib["name"]
                values[name] = restore(entry, translated, tokens)

    for entry in missing:
        if len(root):
            root[-1].tail = "\n    "
        else:
            root.text = "\n    "
        localized = values[entry.attrib["name"]]
        localized.attrib.update(entry.attrib)
        localized.tail = "\n"
        root.append(localized)


def write_resources(path, root):
    payload = ET.tostring(root, encoding="utf-8", xml_declaration=True) + b"\n"
    path.parent.mkdir(parents=True, exist_ok=True)
    with NamedTemporaryFile(dir=path.parent, prefix=".strings-", suffix=".tmp", delete=False) as file:
        temporary_path = Path(file.name)
        try:
            file.write(payload)
            file.close()
            temporary_path.replace(path)
        finally:
            temporary_path.unlink(missing_ok=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--locale", nargs="+", choices=LOCALES, default=LOCALES)
    parser.add_argument("--dry-run", action="store_true", help="List missing strings without network calls or writes.")
    args = parser.parse_args()
    api_key = os.environ.get("GOOGLE_TRANSLATE_API_KEY", "").strip()
    source_path = RES_DIR / "values" / "strings.xml"
    try:
        source = [
            entry
            for entry in read_resources(source_path).findall("string")
            if entry.get("translatable") != "false"
        ]
        for locale in dict.fromkeys(args.locale):
            path = RES_DIR / f"values-{locale}" / "strings.xml"
            root = read_resources(path) if path.is_file() else ET.Element("resources")
            existing = {entry.get("name") for entry in root.findall("string")}
            missing = [entry for entry in source if entry.attrib["name"] not in existing]
            if args.dry_run or not missing:
                print(f"{path.parent.name}/{path.name}: {len(missing)} missing strings")
                continue
            if not api_key:
                raise ValueError("set GOOGLE_TRANSLATE_API_KEY to enable translation")
            try:
                populate(root, missing, locale, api_key)
                write_resources(path, root)
            except ValueError as error:
                raise ValueError(f"{locale}: {error}") from error
            print(f"{path.parent.name}/{path.name}: added {len(missing)} strings")
    except (OSError, ET.ParseError, ValueError) as error:
        parser.exit(1, f"localize_strings: {error}\n")


if __name__ == "__main__":
    main()

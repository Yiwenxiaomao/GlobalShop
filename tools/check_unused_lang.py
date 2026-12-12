"""Finds language keys that nothing can ever show.

A key that no code names is a word nobody can ever see: leftover from a feature that was removed, or from
one that was renamed half way. They are invisible in play and invisible in every other check — the i18n
check compares the two languages with each other, and the package-docs check asks whether a file exists,
not whether what it says is still true. This project removed a whole window not long ago and left three
of its keys behind; this is the check that would have caught them.

Two ways a key counts as used. Most are named outright, as a literal in a Component.translatable call or
in the enum that carries them. The rest are built at run time from a prefix and a name — every feature's
result enum does that — so the prefixes are read out of the sources too, from anything that concatenates
a globalshop string. The prefix does not have to end in a dot: the check-in window numbers its days as
"globalshop.checkin.day" plus the number.

Keys outside the globalshop namespace are skipped. Vanilla derives those from a registry id — block.,
item., container. and the like — and nothing in this mod names them, which is not the same as their
having no user.

Anything left over is reported, and the check fails: a word with no way to reach it is the same kind of
mess as a window with no way to open it.
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
LANG = ROOT / "src/main/resources/assets/globalshop/lang"
SOURCES = ROOT / "src/main/java"

# Where keys are built rather than written: `return "globalshop.x.result." + name()...`, and the same
# shape inline as `"globalshop.checkin.day" + number`.
PREFIX_PATTERNS = (
    re.compile(r'return\s+"(globalshop\.[A-Za-z0-9_.]+)"\s*\+'),
    re.compile(r'"(globalshop\.[A-Za-z0-9_.]+)"\s*\+'),
)
LITERAL = re.compile(r'"(globalshop\.[A-Za-z0-9_.]+)"')


def java_text():
    """Every line of every Java source, joined."""
    return "\n".join(path.read_text(encoding="utf-8") for path in SOURCES.rglob("*.java"))


def main():
    blob = java_text()
    literals = set(LITERAL.findall(blob))
    prefixes = set()
    for pattern in PREFIX_PATTERNS:
        prefixes.update(pattern.findall(blob))

    english = json.loads((LANG / "en_us.json").read_text(encoding="utf-8"))
    chinese = json.loads((LANG / "zh_cn.json").read_text(encoding="utf-8"))

    problems = []

    for key in sorted(english):
        if not key.startswith("globalshop."):
            # Vanilla's own namespace rule: these are built from a registry id.
            continue
        if key in literals:
            continue
        if any(key.startswith(prefix) for prefix in prefixes):
            continue
        problems.append(f"nothing names the key {key}")

    for key in sorted(set(english) - set(chinese)):
        problems.append(f"{key} is in English but not in Chinese")
    for key in sorted(set(chinese) - set(english)):
        problems.append(f"{key} is in Chinese but not in English")

    if problems:
        print(f"UNUSED LANG: {len(problems)} problem(s)")
        for line in problems[:40]:
            print(f"  - {line}")
        if len(problems) > 40:
            print(f"  ... and {len(problems) - 40} more")
        sys.exit(1)

    print(f"UNUSED LANG: clean -- every globalshop key is reachable")
    print(f"  ({len(literals)} named outright, {len(prefixes)} prefixes allowed for the built ones)")


main()

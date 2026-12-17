"""Check each source line against README; sources are read-only and never executed."""
import os
from pathlib import Path
import re


root = Path(__file__).resolve().parent.parent
sources = Path(os.environ.get(
    "SKRIPT_SOURCES", "/opt/hwboss/plugins/Skript/scripts"))
names = ("hw-bosscountdown.sk", "hw-kingdoom.sk", "hw-field.sk")
rows = {name: [] for name in names}
readme = (root / "README.md").read_text()
for match in re.finditer(r"^\| (hw-[\w-]+\.sk) \| ([^|]+) \| ([^|]+) \|$", readme, re.M):
    name, span, target = match.groups()
    assert name in rows, f"Unknown source: {name}"
    bounds = re.fullmatch(r"(\d+)(?:–(\d+))?", span.strip())
    assert bounds, f"Invalid range: {name}: {span}"
    lo, hi = int(bounds[1]), int(bounds[2] or bounds[1])
    rows[name].append((lo, hi, target))

java = root / "src/main/java/jp/chiikawa/hwbossarena"
binding = (java / "commands/ArenaCommands.java").read_text().split("private void bind")[0]
binding += (java / "king/KingCommands.java").read_text().split("public void register()", 1)[1].split("private void second", 1)[0]
registered = set(re.findall(r'"(hw\w+)"', binding))
descriptor = (root / "src/main/resources/plugin.yml").read_text().split("commands:\n", 1)[1].split("permissions:\n", 1)[0]
declared = set(re.findall(r"^  (\w+):$", descriptor, re.M))
all_commands = set()
for name in names:
    source = sources / name
    if not source.exists():
        source = sources / ("-" + name)  # 移植後に無効化された原本も読み取り専用で照合する。
    lines = source.read_text().splitlines()
    assigned = {}
    assert rows[name], f"Missing mapping table: {name}"
    for lo, hi, target in rows[name]:
        assert 1 <= lo <= hi <= len(lines), f"Out of range: {name}:{lo}–{hi}"
        # Every implemented row must name a real owner in this project.
        owners = re.findall(r"\b[A-Z][A-Za-z]+(?:Skill|Controller|Manager|Tracker|Commands|Store|Context|Backup|Floor|Def|Log|Damage)\b", target)
        assert owners or "不要：" in target, f"No owner/reason: {name}:{lo}–{hi}"
        for owner in owners:
            assert list(java.rglob(owner + ".java")), f"Missing owner: {owner}"
        for number in range(lo, hi + 1):
            assert number not in assigned, f"Duplicate mapping: {name}:{number}"
            assigned[number] = target
            if "不要：" in target:
                assert not lines[number - 1].strip() or lines[number - 1].lstrip().startswith("#"), f"Executable line excluded: {name}:{number}"
    missing = sorted(set(range(1, len(lines) + 1)) - assigned.keys())
    assert not missing, f"Unmapped lines: {name}: {missing}"
    commands = set(re.findall(r"^command /(\w+)", "\n".join(lines), re.M))
    assert commands <= declared, f"Missing plugin.yml commands: {commands - declared}"
    assert commands <= registered, f"Missing executors: {commands - registered}"
    all_commands.update(commands)
    print(f"PASS: {name}: {len(assigned)}/{len(lines)} lines, {len(commands)} commands, no gaps/overlaps")
print(f"PASS: all {len(all_commands)} source commands declared and bound")

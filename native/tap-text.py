#!/usr/bin/env python3
"""Print the centre of the first uiautomator node whose text or content-desc
matches a regular expression. Exit 1 when nothing matches."""
import re
import sys
import xml.etree.ElementTree as ET

if len(sys.argv) < 3:
    sys.exit(2)
path, pattern = sys.argv[1], sys.argv[2]
try:
    tree = ET.parse(path)
except Exception as exc:  # noqa: BLE001
    print('parse error: %s' % exc, file=sys.stderr)
    sys.exit(1)
rx = re.compile(pattern, re.I)
for node in tree.iter('node'):
    for attr in ('text', 'content-desc'):
        value = node.get(attr) or ''
        if not value:
            continue
        if rx.search(value):
            bounds = node.get('bounds') or ''
            m = re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', bounds)
            if not m:
                continue
            x1, y1, x2, y2 = (int(g) for g in m.groups())
            print('%d %d' % ((x1 + x2) // 2, (y1 + y2) // 2))
            sys.exit(0)
sys.exit(1)

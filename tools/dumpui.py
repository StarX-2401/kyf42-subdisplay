import re
import sys

s = open("work/ui.xml", encoding="utf-8", errors="replace").read()
for m in re.finditer(r'<node[^>]*>', s):
    node = m.group(0)
    t = re.search(r'text="([^"]*)"', node)
    b = re.search(r'bounds="([^"]*)"', node)
    c = re.search(r'class="([^"]*)"', node)
    if t and t.group(1):
        print("%-28s %-18s %s" % (t.group(1)[:28], b.group(1) if b else "", c.group(1).split(".")[-1] if c else ""))

"""Material Icons (SVG) → drawable Androida. Flagi łuków w SVG bywają sklejone, a Android tego nie czyta."""
import re, sys
from pathlib import Path
src, dst = Path(sys.argv[1]), Path(sys.argv[2])
N = {'M':2,'L':2,'H':1,'V':1,'C':6,'S':4,'Q':4,'T':2,'A':7,'Z':0}
num = re.compile(r'[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?')
def norm(d):
    out, i, cmd = [], 0, None
    while i < len(d):
        c = d[i]
        if c.isspace() or c == ',': i += 1; continue
        if c.isalpha(): cmd = c; i += 1; out.append(c); 
        if cmd.upper() == 'Z': continue
        args = []
        while len(args) < N[cmd.upper()]:
            while d[i].isspace() or d[i] == ',': i += 1
            if cmd.upper() == 'A' and len(args) in (3, 4): args.append(d[i]); i += 1; continue
            m = num.match(d, i); args.append(m.group()); i = m.end()
        out.append(','.join(args) + ' ')
    return ''.join(out).strip()
for name in sys.argv[3:]:
    s = (src / f"{name}.svg").read_text()
    s = re.sub(r'<path[^>]*fill="none"[^>]*/>', '', s)
    ds = re.findall(r'<path[^>]*\sd="([^"]+)"', s)
    for x, y, r in re.findall(r'<circle cx="([\d.]+)" cy="([\d.]+)" r="([\d.]+)"', s):
        ds.append(f"M{float(x)-float(r)} {y}a{r} {r} 0 1 0 {2*float(r)} 0a{r} {r} 0 1 0 -{2*float(r)} 0z")
    assert ds, name
    p = ''.join(f'\n    <path android:fillColor="#FFFFFF" android:pathData="{norm(d)}" />' for d in ds)
    (dst / f"i_{name}.xml").write_text(f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">{p}\n</vector>\n')

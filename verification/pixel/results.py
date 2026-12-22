"""Summarize two passes on the holdout from verification/Check.java."""
import ast, math, sys, statistics
from pathlib import Path
from collections import defaultdict
truth={line.split()[0]:set(ast.literal_eval(line.split(' ',1)[1].split(' ->')[0])) for line in Path('verification/holdout.txt').read_text().splitlines() if '.jpg ' in line}
rows=defaultdict(list)
base={}
raw=Path(sys.argv[1]).read_text().splitlines()
assert raw[-1]=='DONE'
for line in raw[:-1]:
    if line.startswith('START'):continue
    mode,name,infer,total,inter,union,ids=line.split(' ',6)
    guesses=set(ast.literal_eval(ids))
    if mode=='onnx':base.setdefault(name,guesses)
    target=truth[name]
    rows[mode].append((float(infer),float(total),len(guesses&target),len(guesses-target),len(target-guesses),int(inter),int(union),int(base[name]==guesses),name))
print('Mode     N  infer  total    p95  TP FP FN   P     R    maskIoU match')
for mode,data in rows.items():
    inf,allms,tp,fp,fn,inter,union,exact,names=zip(*data)
    assert set(names)==set(truth) and len(names)==2*len(truth)
    print(f'{mode:6s} {len(data):3d} {statistics.median(inf):6.1f} {statistics.median(allms):6.1f} {sorted(allms)[math.ceil(.95*len(data))-1]:6.1f} {sum(tp):3d} {sum(fp):2d} {sum(fn):2d} {sum(tp)/(sum(tp)+sum(fp)):.1%} {sum(tp)/(sum(tp)+sum(fn)):.1%} {sum(inter)/sum(union):.3%} {sum(exact)}')

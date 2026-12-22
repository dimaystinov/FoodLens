"""Summarize paired camera preprocessing trials against the frozen FoodSeg103 labels."""
from pathlib import Path
import ast
import statistics
import sys

truth = {}
for row in Path('verification/holdout.txt').read_text().splitlines():
    if '.jpg ' in row:
        file, remaining = row.split(' ', 1)
        truth[file] = set(ast.literal_eval(remaining.split(' ->')[0]))
data = {k: {} for k in ('old', 'square', 'dual')}
lines = Path(sys.argv[1]).read_text().splitlines()
assert lines[-1] == "DONE"
for row in lines[:-1]:
    mode, file, _, ms, _, _, labels = row.split(' ', 6)
    assert file not in data[mode]
    data[mode][file] = float(ms), set(ast.literal_eval(labels))

print('Mode     TP  FP  FN  Exact Empty Precision Recall F1    Median (ms)')
for mode, trial in data.items():
    assert set(trial) == set(truth) and len(trial) == 24
    tp = fp = fn = exact = empty = 0
    elapsed = []
    for file, (ms, ids) in trial.items():
        labels = truth[file]
        tp += len(ids & labels)
        fp += len(ids - labels)
        fn += len(labels - ids)
        exact += ids == labels
        empty += not ids
        elapsed.append(ms)
    print(f'{mode:7} {tp:3} {fp:3} {fn:3} {exact:5} {empty:5} {tp/max(1,tp+fp):9.1%} '
          f'{tp/(tp+fn):6.1%} {2*tp/(2*tp+fp+fn):5.3f} {statistics.median(elapsed):5.1f}')

"""Public FoodSeg103 subset. No user photos. Mode 'holdout' excludes tuning images."""
import sys
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
from huggingface_hub import HfApi,hf_hub_download
repo='justinsiow/FoodSeg103'
data=HfApi().dataset_info(repo,revision='1b67162b180615695f240b26e8dbb714a542bc8c')
files=[s.rfilename for s in data.siblings]
labels=set(files)
test=[f for f in files if '/img_dir/test/' in f and f.endswith('.jpg')]
mode=sys.argv[1] if len(sys.argv)>1 else 'test'
assert mode in ['test','holdout']
def fetch(f):
 label=f.replace('img_dir','ann_dir').replace('.jpg','.png')
 if label not in labels:return
 for path in [f,label]:
  hf_hub_download(repo,path,local_dir='out/'+mode,repo_type='dataset',revision=data.sha)
print(data.sha)
with ThreadPoolExecutor(4) as pool:list(pool.map(fetch,test[0 if mode=='test' else 1::4]))

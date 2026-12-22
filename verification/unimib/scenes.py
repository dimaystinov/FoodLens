"""Non-cafeteria reference images for routing. Never load a FoodSeg test image for training."""
from concurrent.futures import ThreadPoolExecutor
from huggingface_hub import HfApi, hf_hub_download
from features import assets, variants
import onnxruntime as rt
from pathlib import Path
import numpy as np
from PIL import Image,ImageOps

repo='justinsiow/FoodSeg103'
rev='1b67162b180615695f240b26e8dbb714a542bc8c'
def fetch(name):
    for attempt in range(3):
        try:return hf_hub_download(repo,name,local_dir='scenes',repo_type='dataset',revision=rev)
        except Exception:
            if attempt==2:raise

if __name__=='__main__':
    files=sorted(s.rfilename for s in HfApi().dataset_info(repo,revision=rev).siblings
                 if '/img_dir/train/' in s.rfilename and s.rfilename.endswith('.jpg'))
    assert len(files)==100
    opts=rt.SessionOptions();opts.intra_op_num_threads=3;opts.inter_op_num_threads=1
    model=rt.InferenceSession(str(assets/'meal.onnx'),opts,providers=['CPUExecutionProvider'])
    with ThreadPoolExecutor(3) as pool:
        for i,path in enumerate(pool.map(fetch,files)):
            dest=Path('scenes')/(Path(path).stem+'.npy')
            if dest.exists():continue
            with Image.open(path) as raw:
                image=ImageOps.exif_transpose(raw).convert('RGB')
            features=[]
            for frame,_ in variants(path[-12:],image,Image.new('L',image.size),True):
                x=np.asarray(frame,dtype=np.float32).transpose(2,0,1)[None]/255.
                f=model.run([model.get_outputs()[-1].name],{'images':x})[0][0]
                features.append(f.astype(np.float16))
            np.save(dest,features)
            print(i,flush=True)

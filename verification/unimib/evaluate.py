"""Evaluate unmodified Java FoodLens decoders without sending reference polygons to the model."""
import collections
import subprocess
import struct
import argparse
import hashlib
from features import *
from PIL import Image

cwd=here.parents[1]/'.local/verification'

def frames(names,archive,annotations,ids):
    with zipfile.ZipFile(archive) as z:
        lookup={Path(f).stem.replace('(0)',''):f for f in z.namelist() if f.endswith('.jpg')}
        for n in names:
            image,mask,regions=decode(z.read(lookup[n]),annotations[n],ids)
            rgb,mask=next(variants(n,image,mask,False))
            truth=np.array(ids)[np.asarray(mask.resize((128,128),Image.Resampling.NEAREST))]
            yield n,rgb.tobytes(),truth,set(regions)-{-1,-2,0}

def foodseg():
    for path in sorted((cwd/'out/holdout/Images/img_dir/test').glob('*.jpg')):
        with Image.open(path) as src:
            rgb=ImageOps.fit(src.convert('RGB'),(512,512),method=Image.Resampling.BILINEAR)
        with Image.open(path.parents[2]/'ann_dir/test'/path.with_suffix('.png').name) as src:
            truth=np.asarray(ImageOps.fit(src,(128,128),method=Image.Resampling.NEAREST)).astype(int)
        truth[truth==96]=95
        truth[truth>102]=-1
        y,x=np.ogrid[:128,:128]
        truth[(y+.5-64)**2+(x+.5-64)**2>(.45*128)**2]=-1
        counts=np.bincount(truth[truth>0],minlength=103)
        yield path.stem,rgb.tobytes(),truth,set(int(i) for i in np.flatnonzero(counts>=21))

def measure(images,count,checkpoint,control=False):
    cmd=['java','-ea','-cp','classes:ort.jar','studio.foodlens.TrayCheck',str(checkpoint)]
    rows=[]
    cm=np.zeros((2,103,103),np.int64)
    totals=[collections.Counter(),collections.Counter()]
    with subprocess.Popen(cmd,cwd=cwd,stdin=subprocess.PIPE,stdout=subprocess.PIPE) as proc:
        proc.stdin.write(struct.pack('>i',count))
        for filename,pixels,truth,gt in images:
            proc.stdin.write(pixels);proc.stdin.flush()
            buf=proc.stdout.read(2*128*128+1)
            assert len(buf)==2*128*128+1
            pair=np.frombuffer(buf[:-1],dtype=np.uint8).reshape((2,128,128))
            row=dict(file=filename,reference=sorted(gt),routed=bool(buf[-1]))
            if not row['routed']:assert np.array_equal(pair[0],pair[1])
            for i,mask in enumerate(pair):
                # Full-image class presence. Include every predicted class, including
                # categories outside the training mapping. Merge the two bean IDs.
                values=mask[truth>=0] if control else mask.flatten()
                classes=np.flatnonzero(np.bincount(values,minlength=103)>=(21 if control else 48))
                pred=set(map(int,classes))-{0}
                row[['before','after'][i]]=sorted(pred)
                totals[i].update(tp=len(gt&pred),fp=len(pred-gt),fn=len(gt-pred))
                valid=truth>=0
                cm[i]+=np.bincount(truth[valid]*103+mask[valid],minlength=103**2).reshape(103,103)
            rows.append(row)
            if len(rows)%50==0:print('paired',len(rows),flush=True)
        proc.stdin.close()
        assert proc.wait()==0 and len(rows)==count
    for stats,matrix in zip(totals,cm):
        tp,fp,fn=stats['tp'],stats['fp'],stats['fn']
        area=matrix.sum(1)
        iou=matrix.diagonal()/np.maximum(area+matrix.sum(0)-matrix.diagonal(),1)
        stats.update(precision=tp/max(tp+fp,1),recall=tp/(tp+fn),f1=2*tp/(2*tp+fp+fn),
                     miou=float(iou[1:][area[1:]>0].mean()))
    metrics=dict(count=count,adapted=sum(r['routed'] for r in rows),before=totals[0],after=totals[1],
                 sha256=hashlib.sha256(checkpoint.read_bytes()).hexdigest())
    print(metrics,flush=True)
    return dict(**metrics,rows=rows)

if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('--control',action='store_true')
    parser.add_argument('--model',type=Path,default=assets/'trays.onnx')
    args=parser.parse_args()
    if args.control:
        results=measure(foodseg(),24,args.model.resolve(),True)
        out='control'
    else:
        annotations,parts,ids=metadata()
        results=measure(frames(parts['test'],'unimib.zip',annotations,ids),360,args.model.resolve())
        out='heldout'
    Path(out+'.json').write_text(json.dumps(results,ensure_ascii=False)+'\n')

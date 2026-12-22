"""Build segmentation targets from the UNIMIB2016 MATLAB polygons and cache frozen YOLO features."""
from pathlib import Path
import argparse
import io
import json
import random
import time
import zipfile
import zlib

import numpy as np
from PIL import Image, ImageOps, ImageDraw, ImageEnhance
from scipy.io import loadmat

here = Path(__file__).resolve().parent
assets = here.parents[1] / "example/android/app/src/main/assets"
# -1 represents a genuine food region with no unambiguous FoodLens label.
# -2 is a packaged item, not a plated meal. Neither is assigned a nutrient profile.
mapping = {
    'pane':58,'focaccia_bianca':58,'carote':84,'patate/pure':70,'fagiolini':95,
    'yogurt':-2,'budino':7,'spinaci':77,'pizza':61,'mele':25,'arancia':44,
    'lasagna_alla_bolognese':64,'pizzoccheri':64,'orecchiette_(ragu)':64,
    'patatine_fritte':3,'insalata_mista':102,'insalata_2_(uova mais)':102,
    'pere':38,'banane':29,'salmone_(da_menu_sembra_spada_in_realta)':54,
    'pesce_2_(filetto)':54,'merluzzo_alle_olive':54,'pesce_(filetto)':54,
    'cavolfiore':72,'rucola':77,'stinco_di_maiale':47,'mandarini':-2,
}
def category(name):
    for prefix,value in [('pasta_',64),('riso_',66),('torta_salata',67),('torta_',10),
                         ('minestra',57),('passato_',57),('crema_zucca',57)]:
        if name.startswith(prefix):return value
    return mapping.get(name,-1)

def metadata():
    # The annotations are stored as a MATLAB containers.Map in the v5 subsystem.
    raw=Path('annotations.mat').read_bytes()
    sub=loadmat(io.BytesIO(raw))['__function_workspace__'].tobytes()
    mat=raw[:116]+bytes(8)+sub[:4]+sub[8:16+int.from_bytes(sub[12:16],'little')]
    d=loadmat(io.BytesIO(mat),squeeze_me=True,struct_as_record=False)
    m=d['__function_workspace__'].item().MCOS[0][3][2]
    annotations=dict(zip(m.keys,m.values))
    names=[loadmat(f+'.mat',simplify_cells=True)[f].tolist() for f in ('TrainingSet','TestSet')]
    train,test=names
    assert len(set(train))==650 and len(set(test))==360 and set(train).isdisjoint(test)
    assert {p['file'][:-4] for p in json.loads((here/'plates.json').read_text())}<=set(test)
    # Define a fixed development subset in the training split, independent of all test frames.
    dev=set(random.Random(871).sample(train,65))
    parts={'fit':[n for n in train if n not in dev], 'dev':sorted(dev),'test':test}
    ids=sorted({category(a[1]) for n in train for a in np.atleast_2d(annotations[n])}|{0})
    return annotations,parts,[0]+[v for v in ids if v]

def decode(data,objects,ids):
    with Image.open(io.BytesIO(data)) as original:
        orientation=original.getexif().get(274,1)
        w,h=original.size
        original.draft('RGB',(800,600))
        picture=ImageOps.exif_transpose(original).convert('RGB')
    # Polygons describe raw JPEG pixels, prior to applying EXIF.
    k=512/max(w,h)
    target=Image.new('L',(round(w*k),round(h*k)))
    draw=ImageDraw.Draw(target)
    regions=[]
    for a in np.atleast_2d(objects):
        label=category(a[1])
        points=np.asarray(a[4]).reshape(-1,2)
        draw.polygon([tuple(p) for p in (points-1)*k],fill=ids.index(label))
        regions.append(label)
    rotate={3:Image.Transpose.ROTATE_180,6:Image.Transpose.ROTATE_270,8:Image.Transpose.ROTATE_90}
    if orientation!=1:target=target.transpose(rotate[orientation])
    return picture,target,regions

def variants(name,image,mask,training):
    size=(512,512)
    yield ImageOps.pad(image,size,color=(114,114,114)),ImageOps.pad(mask,size,method=Image.Resampling.NEAREST)
    if not training:return
    rng=random.Random(name)
    for i in range(2):
        rgb=ImageEnhance.Brightness(image).enhance(rng.uniform(.78,1.15))
        rgb=ImageEnhance.Color(rgb).enhance(rng.uniform(.7,1.3))
        angle=rng.choice([0,90,180,270])+rng.uniform(-13,13)
        scale=rng.uniform(.77,1.12) if not i else rng.uniform(1.18,1.72)
        off=[round(rng.uniform(-1,1)*max(20,(scale-1)*190)) for _ in range(2)]
        pair=[]
        for img,fill,resample in [(rgb,(114,114,114),Image.Resampling.BILINEAR),(mask,0,Image.Resampling.NEAREST)]:
            side=round(scale*512)
            view=ImageOps.pad(img,(side,side),method=resample,color=fill)
            if i:view=ImageOps.mirror(view)
            view=view.rotate(angle,resample=resample,fillcolor=fill)
            frame=Image.new(img.mode,size,fill)
            frame.paste(view,((512-side)//2+off[0],(512-side)//2+off[1]))
            pair.append(frame)
        yield tuple(pair)

def extract(name,data,objects,ids,training,model,dest):
    image,mask,regions=decode(data,objects,ids)
    features=[];labels=[]
    for frame,seg in variants(name,image,mask,training):
        x=np.asarray(frame,dtype=np.float32).transpose(2,0,1)[None]/255.
        f=model.run([model.get_outputs()[-1].name],{'images':x})[0][0]
        assert f.shape==(128,32,32) and np.isfinite(f).all()
        features.append(f.astype(np.float16))
        labels.append(np.asarray(seg.resize((128,128),Image.Resampling.NEAREST)))
    tmp=dest.with_suffix('.tmp')
    with tmp.open('wb') as stream:
        np.savez(stream,x=features,y=labels,objects=np.array(regions,dtype=np.int16))
    tmp.replace(dest)

def main():
    import onnxruntime as rt
    parser=argparse.ArgumentParser()
    parser.add_argument('--stream',action='store_true',help='allow locally cached tail.bin while ZIP is downloading')
    args=parser.parse_args()
    annotations,parts,ids=metadata()
    cache=Path('features');cache.mkdir(exist_ok=True)
    (cache/'split.json').write_text(json.dumps(dict(**parts,ids=ids),indent=1))
    opts=rt.SessionOptions();opts.intra_op_num_threads=3;opts.inter_op_num_threads=1
    model=rt.InferenceSession(str(assets/'meal.onnx'),opts,providers=['CPUExecutionProvider'])
    print(ids,model.get_inputs()[0].name,flush=True)
    archive=Path('unimib.zip')
    if args.stream:
        tail=Path('tail.bin').read_bytes()
        with zipfile.ZipFile(io.BytesIO(tail)) as index:
            entries=index.infolist()
        for f in entries:f.header_offset+=archive.stat().st_size-len(tail)
    else:
        with zipfile.ZipFile(archive) as index:entries=index.infolist()
    items={Path(f.filename).stem.replace('(0)',''):f for f in entries if f.filename.endswith('.jpg')}
    todo={n:part for part,rows in parts.items() for n in rows if not (cache/(n+'.npz')).exists()}
    assert set(todo)<=items.keys()
    while todo:
        before=len(todo)
        with archive.open('rb') as stream:
            for n,part in list(todo.items()):
                entry=items[n]
                stream.seek(entry.header_offset)
                header=stream.read(30)
                if header[:4]!=b'PK\x03\x04' and args.stream:continue
                assert header[:4]==b'PK\x03\x04'
                stream.seek(int.from_bytes(header[26:28],'little')+int.from_bytes(header[28:30],'little'),1)
                pos=stream.tell()
                if args.stream:
                    stream.seek(pos+entry.compress_size-64)
                    if not any(stream.read(64)):continue
                    stream.seek(pos)
                data=stream.read(entry.compress_size)
                try:
                    if entry.compress_type==8:data=zlib.decompress(data,-15)
                    if zlib.crc32(data)!=entry.CRC:raise zlib.error('CRC '+n)
                except zlib.error:
                    if args.stream:continue
                    raise
                extract(n,data,annotations[n],ids,part!='test',model,cache/(n+'.npz'))
                del todo[n]
                if len(todo)%10==0:print(1010-len(todo),n,flush=True)
        if len(todo)==before:time.sleep(10)
if __name__=='__main__':main()

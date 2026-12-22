"""Fine-tune a dense decoder for the FoodLens YOLOv8n stride-16 feature map."""
from pathlib import Path
import argparse, json, time, random
import numpy as np
import torch
from torch import nn
import torch.nn.functional as F

SEED=871
root=Path('features')
split=json.loads((root/'split.json').read_text())
classes=len(split['ids'])

def conv(cin,cout,k):
    return nn.Sequential(nn.Conv2d(cin,cout,k,padding=k//2,bias=False),nn.BatchNorm2d(cout),nn.SiLU())

class Decoder(nn.Module):
    def __init__(self):
        super().__init__()
        self.layers=nn.Sequential(nn.BatchNorm2d(128),nn.Dropout2d(.08),conv(128,96,1),
            conv(96,96,3),nn.Dropout2d(.12),conv(96,64,3),nn.Conv2d(64,classes*4,1),nn.PixelShuffle(2))
    def forward(self,x):return self.layers(x)

class Router(nn.Module):
    def __init__(self):
        super().__init__()
        self.layers=nn.Sequential(nn.BatchNorm1d(256),nn.Dropout(.35),nn.Linear(256,48),nn.ReLU(),
                                  nn.Dropout(.25),nn.Linear(48,1))
    def forward(self,x):
        return self.layers(torch.cat([x.mean((2,3)),x.amax((2,3))],1))

class Combined(nn.Module):
    def __init__(self,head,router):
        super().__init__();self.head=head;self.router=router
    def forward(self,x):
        return self.head(x).softmax(1),self.router(x).sigmoid()

def data(names,views=3):
    x,y=[],[]
    for name in names:
        with np.load(root/(name+'.npz')) as file:
            x.append(file['x'][:views])
            y.append(file['y'][:views,1::2,1::2])
    return torch.from_numpy(np.concatenate(x)),torch.from_numpy(np.concatenate(y))

def training(train,dev,device,epochs,tune):
    torch.manual_seed(SEED)
    X,Y=data(train)
    if tune:VX,VY=data(dev,1)
    model=Decoder().to(device)
    counts=torch.bincount(Y.flatten().long(),minlength=classes).float()
    weights=(counts[1:].max()/counts.clamp_min(1)).pow(.40).clamp(.24,4)
    weights[0]=.32
    weights=weights.to(device)
    opt=torch.optim.AdamW(model.parameters(),lr=.002,weight_decay=.01)
    X=X.to(device);Y=Y.to(device)
    best=-1;best_epoch=0
    history=[]
    for epoch in range(1,epochs+1):
        start=time.time();model.train()
        order=torch.randperm(len(Y))
        total=torch.zeros([],device=device)
        for i in range(0,len(order),24):
            idx=order[i:i+24].to(device)
            x=X[idx].float();t=Y[idx].long()
            if (i//24+epoch)%2:x=x.flip(3);t=t.flip(2)
            opt.zero_grad(set_to_none=True)
            out=model(x)
            loss=F.cross_entropy(out,t,weight=weights)
            loss.backward();opt.step()
            total+=loss.detach()*len(idx)
        row={'epoch':epoch,'loss':round(total.item()/len(Y),5)}
        if tune:
            score=validate(model,VX,VY,device)
            row['dev_miou']=round(score,5)
            if score>best:best=score;best_epoch=epoch
        row['seconds']=round(time.time()-start,2)
        print(row,flush=True)
        history.append(row)
    return model.cpu().eval(),best_epoch,history

@torch.no_grad()
def validate(model,X,Y,device):
    model.eval()
    pred=torch.cat([model(x.float().to(device)).argmax(1).cpu() for x in X.split(24)])
    cm=torch.bincount((Y.long()*classes+pred).flatten(),minlength=classes**2).reshape(classes,classes)
    iou=cm.diag()/(cm.sum(0)+cm.sum(1)-cm.diag()).clamp_min(1)
    return iou[(cm.sum(1)>0)&(torch.tensor(split['ids'])>0)].mean().item()

def routing(train,dev,negative,negdev):
    torch.manual_seed(SEED)
    def pool(images):
        x=images.float()
        return torch.cat([x.mean((2,3)),x.amax((2,3))],1)
    def inputs(pos,neg):
        a=torch.cat([pool(torch.from_numpy(np.load(root/(n+'.npz'))['x'])) for n in pos])
        b=torch.cat([pool(torch.from_numpy(np.load(n))) for n in neg])
        return torch.cat([a,b]),torch.cat([torch.ones(len(a)),torch.zeros(len(b))])
    x,y=inputs(train,negative)
    model=Router()
    opt=torch.optim.AdamW(model.parameters(),lr=.003)
    for epoch in range(24):
        for idx in torch.randperm(len(y)).split(64):
            opt.zero_grad()
            logits=model.layers(x[idx]).flatten()
            loss=F.binary_cross_entropy_with_logits(logits,y[idx],pos_weight=torch.tensor([len(negative)/len(train)]))
            loss.backward();opt.step()
    model.eval()
    if dev:
        x,y=inputs(dev,negdev)
        z=model.layers(x).flatten().sigmoid().detach()
        print('router dev, incl. augmentations',[(int(((z>=.85)&(y==k)).sum()),int((y==k).sum())) for k in (0,1)],flush=True)
    return model

def export(model,prefix):
    import onnx,onnxruntime as rt
    model.eval()
    x=torch.randn(1,128,32,32)
    path=prefix+'.onnx'
    torch.onnx.export(model,x,path,input_names=['features'],output_names=['masks','tray'],opset_version=17,dynamo=False)
    m=onnx.load(path)
    onnx.helper.set_model_props(m,{'ids':','.join(map(str,split['ids']))})
    onnx.checker.check_model(m)
    onnx.save(m,path)
    check=rt.InferenceSession(path,providers=['CPUExecutionProvider']).run(None,{'features':x.numpy()})
    for a,b in zip(check,model(x)):np.testing.assert_allclose(a,b.detach().numpy(),rtol=.001,atol=.00002)
    print('ONNX validated',path,flush=True)

if __name__=='__main__':
    arg=argparse.ArgumentParser()
    arg.add_argument('--pilot',action='store_true')
    arg.add_argument('--epochs',type=int,default=22)
    arg.add_argument('--device',default='mps' if torch.backends.mps.is_available() else 'cpu')
    args=arg.parse_args()
    torch.set_num_threads(4)
    train,dev=split['fit'],split['dev']
    negative=sorted(Path('scenes').glob('*.npy'))
    random.Random(SEED).shuffle(negative)
    if args.pilot:
        train,dev=([n for n in part if (root/(n+'.npz')).exists()] for part in (train,dev))
        train=train[:80];dev=dev[:12]
    else:assert len(negative)==100 and len(train)==585 and len(dev)==65
    print(torch.__version__,args.device,len(train),len(dev),len(negative),flush=True)
    head,best,curve=training(train,dev,args.device,args.epochs,True)
    router=routing(train,dev,negative[10:],negative[:10])
    print('selected',best,flush=True)
    prefix='pilot' if args.pilot else 'trays'
    if not args.pilot:
        head,_,final=training(train+dev,[],args.device,best,False)
        router=routing(train+dev,[],negative,[])
        Path('metrics.json').write_text(json.dumps(dict(validation=curve,epochs=best,fit=final),indent=2))
    export(Combined(head,router),prefix)

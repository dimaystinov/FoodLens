"""Convert the fixed FoodLens YOLOv8n graph into a static NHWC LiteRT graph.
Leave DFL and NMS to Android so only supported operators run on the GPU.
"""
from pathlib import Path
import flatbuffers
import numpy as np
import onnx
from ai_edge_litert import schema_py_generated as t
from onnx.numpy_helper import to_array

root = Path("example/android/app/src/main/assets")
src = onnx.shape_inference.infer_shapes(onnx.load(root/"meal.onnx"))
params = {a.name:to_array(a) for a in src.graph.initializer}
shapes = {a.name:[d.dim_value for d in a.type.tensor_type.shape.dim]
          for a in [*src.graph.input,*src.graph.value_info,*src.graph.output]}
m = t.ModelT()
m.version=3
m.description="FoodLens YOLOv8n FoodSeg103 NHWC. Raw heads and features."
m.buffers=[t.BufferT()]
m.operatorCodes=[]
g=t.SubGraphT()
m.subgraphs=[g]
g.tensors=[];g.operators=[];g.name="FoodLens"
ids={}
def tensor(name,shape=None,data=None):
    a=t.TensorT()
    a.name=name
    if data is not None:
        data=np.asarray(data)
        a.type=t.TensorType.INT32 if data.dtype==np.int32 else t.TensorType.FLOAT32
        a.buffer=len(m.buffers)
        b=t.BufferT();b.data=np.frombuffer(data.tobytes(),np.uint8)
        m.buffers.append(b)
        a.shape=list(data.shape)
    elif shape is not None:a.shape=shape
    else:
        n,c,h,w=shapes[name]
        a.shape=[n,h,w,c]
    a.hasRank=True
    ids[name]=len(g.tensors)
    g.tensors.append(a)
    return ids[name]
def const(arr):
    return tensor('k'+str(len(m.buffers)),data=arr)
def ints(arr):
    return const(np.array(arr,dtype=np.int32))
def op(name,inp,out,opt=None,version=1,**kw):
    code=getattr(t.BuiltinOperator,name)
    a=t.OperatorT();a.inputs=inp;a.outputs=out
    k=t.OperatorCodeT();k.builtinCode=code;k.deprecatedBuiltinCode=min(code,127);k.version=version
    a.opcodeIndex=len(m.operatorCodes);m.operatorCodes.append(k)
    if opt:
        a.builtinOptionsType=getattr(t.BuiltinOptions,opt+'Options')
        a.builtinOptions=getattr(t,opt+'OptionsT')()
        for p,v in kw.items():
            assert hasattr(a.builtinOptions,p),p
            setattr(a.builtinOptions,p,v)
    g.operators.append(a)
g.inputs=[tensor('images')]
heads=[f'/model.22/Concat_{i}_output_0' for i in [1,2,3]]
coeff=[f'/model.22/cv4.{i}/cv4.{i}.2/Conv_output_0' for i in range(3)]
outnames=heads+coeff+['output1','/model.12/cv2/act/Mul_output_0']
want=set(outnames)
for node in reversed(src.graph.node):
    if any(v in want for v in node.output):
        want.update(node.input)
for node in src.graph.node:
    if not any(v in want for v in node.output):continue
    typ=node.op_type
    cfg={a.name:onnx.helper.get_attribute_value(a) for a in node.attribute}
    inp=[ids[v] for v in node.input if v in ids]
    out=[tensor(v) for v in node.output]
    if typ=='Conv':
        weights,bias=[params[k] for k in node.input[1:]]
        assert cfg.get('group',1)==1 and cfg['dilations']==[1,1]
        step=cfg['strides'][0];pad=cfg['pads'][0]
        if step>1 and pad:
            n,h,w,c=g.tensors[inp[0]].shape
            new=tensor(node.name+'_padded',[n,h+1,w+1,c])
            op('PAD',[inp[0],ints([[0,0],[1,0],[1,0],[0,0]])],[new],'Pad')
            inp=[new]
        op('CONV_2D',inp+[const(weights.transpose(0,2,3,1)),const(bias)],out,'Conv2D',
           strideH=step,strideW=step,padding=t.Padding.SAME if pad and step==1 else t.Padding.VALID)
    elif typ=='ConvTranspose':
        weights,bias=[params[k] for k in node.input[1:]]
        op('TRANSPOSE_CONV',[ints(g.tensors[out[0]].shape),const(weights.transpose(1,2,3,0)),*inp,const(bias)],out,
           'TransposeConv',version=3,strideH=2,strideW=2,padding=t.Padding.VALID)
    elif typ=='MaxPool':
        op('MAX_POOL_2D',inp,out,'Pool2D',filterHeight=5,filterWidth=5,strideH=1,strideW=1,padding=t.Padding.SAME)
    elif typ=='Resize':
        op('RESIZE_NEAREST_NEIGHBOR',[*inp,ints(g.tensors[out[0]].shape[1:3])],out,'ResizeNearestNeighbor')
    elif typ=='Split':
        assert cfg['axis']==1 and len(set(cfg['split']))==1
        op('SPLIT',[ints(3),*inp],out,'Split',numSplits=len(out))
    elif typ=='Concat':
        op('CONCATENATION',inp,out,'Concatenation',axis=3)
    elif typ in ['Mul','Add']:op(typ.upper(),inp,out,typ)
    elif typ=='Sigmoid':op('LOGISTIC',inp,out)
    else:raise ValueError(typ)
g.outputs=[ids[key] for key in outnames]
b=flatbuffers.Builder(16<<20)
b.Finish(m.Pack(b),file_identifier=b'TFL3')
(root/'meal.tflite').write_bytes(b.Output())
print(len(g.operators),[g.tensors[i].shape for i in g.outputs])
if __name__=='__main__':
    from ai_edge_litert.interpreter import Interpreter
    import onnxruntime as ort
    data=np.random.default_rng(42).random((1,512,512,3),dtype=np.float32)
    rt=Interpreter(model_path=str(root/'meal.tflite'),num_threads=3)
    rt.allocate_tensors()
    rt.set_tensor(rt.get_input_details()[0]['index'],data);rt.invoke()
    outputs=[rt.get_tensor(a['index']).transpose(0,3,1,2) for a in rt.get_output_details()]
    del src.graph.output[:]
    src.graph.output.extend([onnx.helper.make_tensor_value_info(name,onnx.TensorProto.FLOAT,shapes[name]) for name in outnames])
    ref=ort.InferenceSession(src.SerializeToString()).run(None,{'images':data.transpose(0,3,1,2)})
    for a,c in zip(outputs,ref):
        print(a.shape,float(np.max(abs(a-c))),float(np.mean(abs(a-c))))
        assert np.allclose(a,c,rtol=.002,atol=.002)

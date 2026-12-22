"""Rebuild fixed YOLO grid for 512px input. No retraining."""
import onnx, numpy as np, hashlib
from onnx.numpy_helper import to_array,from_array
src='out/model/yolov8_foodseg103.onnx'
assert hashlib.sha256(open(src,'rb').read()).hexdigest()=='d81ba2e44c45cead8c20581f2185928fa1a33fbf0e8643fbce4bdf476df201c5'
m=onnx.load(src)
n=512
grid=[];scale=[]
for s in (8,16,32):
 y,x=np.indices((n//s,n//s))
 grid.append(np.stack((x,y)).reshape(2,-1)+0.5)
 scale.extend([s]*x.size)
anchors=np.concatenate(grid,axis=1)[None,:,:]
for x in m.graph.initializer:
 a=to_array(x).copy()
 if 12096 in a.shape:
  a=(anchors if a.ndim==3 else np.array([scale])).astype(a.dtype)
 elif a.dtype.kind=='i' and 12096 in a:a[a==12096]=len(scale)
 else:continue
 x.CopyFrom(from_array(a,x.name))
for x,shape in zip([*m.graph.input,*m.graph.output],[(1,3,n,n),(1,140,len(scale)),(1,32,n//4,n//4)]):
 for d,v in zip(x.type.tensor_type.shape.dim,shape):d.dim_value=v
del m.graph.value_info[:]
for x in m.metadata_props:
 if x.key=='imgsz':x.value=str([n,n])
onnx.checker.check_model(m,full_check=True)
onnx.save(m,'assets/meal.onnx')
# Expose the 1/16-resolution YOLO neck map to the trainable classifier.
features='/model.12/cv2/act/Mul_output_0'
assert any(features in node.output for node in m.graph.node)
m.graph.output.append(onnx.helper.make_tensor_value_info(features,onnx.TensorProto.FLOAT,[1,128,32,32]))
onnx.checker.check_model(m,full_check=True)
onnx.save(m,'assets/meal.onnx')

"""Integration check using two temporary, anonymous Firebase Auth identities only."""
import base64, json, os, time, urllib.parse, urllib.request, urllib.error
from pathlib import Path
from io import BytesIO
from PIL import Image

config=json.loads(Path('example/android/app/src/main/assets/firebase.json').read_text())
key=config['apiKey']
auth='https://identitytoolkit.googleapis.com/v1/accounts:'
root='projects/'+config['projectId']+'/databases/(default)/documents'
url='https://firestore.googleapis.com/v1/'+root
def request(endpoint, body=None, token=None, expected=200):
    headers={'Content-Type':'application/json'}
    if token: headers['Authorization']='Bearer '+token
    r=urllib.request.Request(endpoint,json.dumps(body).encode() if body else None,headers)
    try:
        with urllib.request.urlopen(r,timeout=20) as res:
            assert res.status==expected,res.status
            return json.load(res)
    except urllib.error.HTTPError as e:
        if e.code!=expected:raise RuntimeError(str(e.code)+' '+json.load(e)['error']['message']) from None

users=[]
try:
    for _ in range(2):users.append(request(auth+'signUp?key='+key,{'returnSecureToken':True}))
    a,b=users
    token=a['idToken']
    path='/users/'+a['localId']+'/'
    data=BytesIO()
    Image.new('RGB',(512,512),(108,207,230)).save(data,'JPEG')
    def write(kind,field):
        return {'update':{'name':root+path+kind+'/test','fields':{'time':{'integerValue':str(int(time.time()*1000))},**field}}}
    docs=[write(kind,{'summary':{'stringValue':'FoodLens synthetic'}}) for kind in ['meals','reviews','telemetry']]
    docs.append(write('photos',{'jpeg':{'bytesValue':base64.b64encode(data.getvalue()).decode()}}))
    request(url+':commit',{'writes':docs},token)
    try:
        for doc in docs:
            uri='https://firestore.googleapis.com/v1/'+doc['update']['name']
            fields=request(uri,token=token)['fields']
            assert fields==doc['update']['fields']
            for other in (None,b['idToken']): request(uri,token=other,expected=403)
        request(url+':commit',{'writes':docs},b['idToken'],403)
        request(url+':commit',{'writes':[write('photos',{'jpeg':{'bytesValue':base64.b64encode(bytes(204801)).decode()}})]},token,403)
        print('Read/write OK, foreign read/write, unauthenticated read and oversized JPEG denied')
    finally:
        request(url+':commit',{'writes':[{'delete':d['update']['name']} for d in docs]},token)
finally:
    for u in users:request(auth+'delete?key='+key,{'idToken':u['idToken']})

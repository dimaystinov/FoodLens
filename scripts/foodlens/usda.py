import csv,re,collections
db={s['description'].lower():s['fdc_id'] for s in csv.DictReader(open('out/food.csv'))}
macros=collections.defaultdict(dict)
for s in csv.DictReader(open('out/food_nutrient.csv')):
 if s['nutrient_id'] in ['1008','1003','1004','1005']:macros[s['fdc_id']][s['nutrient_id']]=s['amount']
with open('assets/foods.tsv','w') as f:
 for i,s in enumerate(open('scripts/foods.txt'),1):
  name,density,pattern=s.strip().split('|',2)
  key=min(filter(re.compile(pattern).match,db),key=len,default='')
  if not key:print(i,name,pattern);continue
  k=db[key]; vals=[macros[k][t] for t in ['1008','1003','1004','1005']]
  print(i,name,density,*vals,k,key,sep='\t',file=f)

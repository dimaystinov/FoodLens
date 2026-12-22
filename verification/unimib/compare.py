"""Recompute all displayed metrics from per-image results, including the independent Pixel run."""
from pathlib import Path
import argparse,base64,collections,hashlib,html,json,statistics

here=Path(__file__).resolve().parent
repo=here.parents[1]
assets=repo/'example/android/app/src/main/assets'
data=here/'run09'
def read(p):return json.loads(p.read_text())
arg=argparse.ArgumentParser()
arg.add_argument('--emulator',action='store_true',help='use Android CPU measurements instead of Pixel GPU')
emulator=arg.parse_args().emulator
prefix='emulator-' if emulator else ''
photos=read(here/'plates.json')
before=read(data/(prefix+'before.json'))
after=read(data/(prefix+'after.json'))
control=read(data/'control.json')
large=read(data/'heldout.json')
name={int(line[0]):html.escape(line[1]) for line in (s.split('\t') for s in (assets/'foods.tsv').read_text().splitlines())}
checksum=hashlib.sha256((assets/'trays.onnx').read_bytes()).hexdigest()
assert checksum==control['sha256']==large['sha256']
assert len(before)==len(after)==len(photos)==16
def pct(x):return f'{100*x:.1f}%'.replace('.',',')
def img(file):return base64.b64encode(file.read_bytes()).decode()

def verify(run):
    assert run['count']==len(run['rows'])==len({r['file'] for r in run['rows']})
    for key in ('before','after'):
        tp=fp=fn=0
        for row in run['rows']:
            pred,truth=set(row[key]),set(row['reference'])
            tp+=len(pred&truth);fp+=len(pred-truth);fn+=len(truth-pred)
        assert [tp,fp,fn]==[run[key][k] for k in ('tp','fp','fn')]
        assert abs(2*tp/(2*tp+fp+fn)-run[key]['f1'])<1e-8
verify(control);verify(large)
assert {item['file'][:-4] for item in photos}<={r['file'] for r in large['rows']}

def scores(frame,res):
    assert frame['file']==res['file'] and len(frame['plates'])==len(res['match'])==len(res['manual'])
    assigned=[j for j in res['match'] if j>=0]
    assert len(assigned)==len(set(assigned))
    s=collections.Counter(plates=len(frame['plates']),found=len(assigned),extraCircles=len(res['auto'])-len(assigned))
    for i,plate in enumerate(frame['plates']):
        j=res['match'][i]
        labels=set(plate['classes'])-{0}
        s['ref']+=len(labels)
        for group,guess in [('auto',set(res['auto'][j][3]) if j>=0 else set()),('manual',set(res['manual'][i]))]:
            s[group]+=len(labels&guess)
            s[group+'Extra']+=len(guess-labels)
    s['autoExtra']+=sum(len(a[3]) for k,a in enumerate(res['auto']) if k not in assigned)
    return s
def summarize(run):
    totals=collections.Counter()
    for f,r in zip(photos,run):totals.update(scores(f,r))
    totals['median']=statistics.median(r['ms'] for r in run)
    return totals
A,B=map(summarize,(before,after))
print('Before',A,'After',B,'adapted',sum(t['adapted'] for t in after))
def table(items):
    return '<table><thead><tr><th>Показатель</th><th>До</th><th>После</th></tr></thead><tbody>'+''.join(
        f'<tr><td>{label}</td><td>{left}</td><td>{right}</td></tr>' for label,left,right in items)+'</tbody></table>'

def svg(frame,res):
    shapes=[]
    for x,y,r,_ in res['auto']:
        shapes.append(f'<circle cx="{x*360}" cy="{y*360}" r="{r*360}" stroke="white" fill="none" stroke-width="2.4" stroke-dasharray="5 3"/>')
    for i,p in enumerate(frame['plates']):
        x,y,r=p['x'],p['y'],p['r']
        color='#7bfbc5' if res['match'][i]>=0 else '#ffae55'
        cy=max(12,y-r+8)
        shapes.append(f'<circle cx="{x}" cy="{y}" r="{r}" stroke="{color}" stroke-width="2" fill="none"/><circle cx="{x}" cy="{cy}" r="11" fill="{color}"/><text x="{x}" y="{cy+5}" font-size="15" font-weight="700" text-anchor="middle">{i+1}</text>')
    return '<svg viewBox="0 0 360 360">'+''.join(shapes)+'</svg>'

def cell(rec,i,truth,manual=False):
    j=rec['match'][i]
    if j<0 and not manual:return '<em>Тарелка пропущена</em>'
    ids=rec['manual'][i] if manual else rec['auto'][j][3]
    return ' '.join('<span class="%s">%s</span>'%('correct' if k in truth else 'extra',name[k]) for k in ids) or '—'

body='''<!doctype html><html lang="ru"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>FoodLens · До и после обучения</title>
<style>
*{box-sizing:border-box}body{margin:38px auto;padding:0 16px;max-width:1080px;color:#192f31;background:#f3f5f4;font:16px/1.5 system-ui,sans-serif}
article,section{margin:18px 0;background:white;padding:22px;border-radius:20px}small{color:#496568}h1{font-size:clamp(34px,5vw,56px);line-height:1.04;letter-spacing:-.05em;margin:15px 0}h2{font-size:24px;line-height:1.25;letter-spacing:-.03em;margin:0 0 15px}
.grid{display:grid;grid-template-columns:1fr 1fr;gap:14px}.grid section{margin:0}header{background:#0b3738;color:#defbf5;padding:20px;border-radius:20px;margin:22px 0}header b{font-size:clamp(22px,3vw,34px);display:block;color:#89fad2}p{max-width:85ch}
table{width:100%;border-collapse:collapse;font-size:15px}th,td{text-align:left;padding:9px 5px;border-bottom:1px solid #dfe7e5;vertical-align:top}th{font-size:14px;color:#4f6266}td:first-child{width:43%}td:last-child{font-weight:600}
figure{aspect-ratio:1;position:relative;margin:0;background:#56656a;border-radius:13px;overflow:hidden}figure{background-image:var(--photo);background-size:contain;background-position:center;background-repeat:no-repeat}svg{position:absolute;width:100%;height:100%;object-fit:contain}figcaption{position:absolute;bottom:6px;left:8px;background:#082a32dd;color:white;border-radius:8px;padding:4px 10px;font-size:14px}
article{display:grid;grid-template-columns:45% 1fr;gap:18px;align-items:center}article h2{margin:5px 0 12px}.correct,.extra{display:inline-block;background:#d3f6e8;color:#006042;padding:2px 6px;border-radius:7px;margin-bottom:3px}.extra{background:#fff0dd;color:#84480c}em{color:#8f522c;font-style:normal}a{color:#08685d}details{margin-top:14px}summary,label{cursor:pointer}footer{margin-top:24px;font-size:14px}
#raw:checked~article svg,#errors:checked~article.perfect{display:none}label{margin-right:16px}
@media(max-width:850px){article{grid-template-columns:1fr}section{padding:16px}.scores{grid-template-columns:1fr}}@media(max-width:540px){article{padding:12px}.grid{gap:7px}th,td{font-size:13px;overflow-wrap:anywhere;padding:7px 3px}body{margin:20px auto;padding:0 10px}header{font-size:14px;padding:14px}table{table-layout:fixed}th:first-child{width:40%}label{font-size:14px}}
</style><body><small>FOODLENS 0.9.1　/　UNIMIB2016</small><h1>Распознавание до и после обучения</h1>
<p>К исходной YOLO добавлен модуль сегментации, обученный на 650 фото подносов. Для выбора между обычным кадром и подносом использованы ещё 100 фото FoodSeg103. Обе версии проверены на одних и тех же тестовых изображениях.</p>'''
body+=f'''<header class="grid"><div>Продукты на своих тарелках · Pixel<b>{A["auto"]} → {B["auto"]} из {B["ref"]}</b></div><div>F1 по названиям на 360 фото · CPU<b>{pct(large["before"]["f1"])} → {pct(large["after"]["f1"])}</b></div></header>'''
body+='<div class="grid scores"><section><h2>Pixel 6 Pro · 16 фото</h2>'+table([
    (label,A[key],B[key]) for label,key in [('Тарелки из 35','found'),('Лишние круги','extraCircles'),('Продукты из 36','auto'),('Лишние метки','autoExtra'),('С ручными кругами','manual'),('Лишние при ручных кругах','manualExtra'),('Медиана, мс','median')]])+f'''<p>{'ONNX CPU, один масштаб, порог 39%, IoU 50%.' if emulator else 'GPU 32. Во время замера телефон был в режиме Doze. Скорость живой камеры не измерялась.'} Новый модуль сработал на {sum(t["adapted"] for t in after)} из 16 фото. Замер включает вычисления и поиск тарелок, без чтения JPEG.</p></section>'''
body+='<section><h2>Вся тестовая часть · 360 фото</h2>'+table([
    (label,*[(pct(large[k][key]) if key not in ('tp','fp','fn') else large[k][key]) for k in ('before','after')])
    for key,label in [('tp','Верно'),('fp','Лишние метки'),('fn','Пропуски'),('precision','Точность'),('recall','Полнота'),('f1','F1'),('miou','Средний IoU масок')]])+f'''<p>ONNX CPU. Каждый класс считается один раз на снимок по всему кадру. На {large["adapted"]} из 360 кадров работал новый модуль. Полностью совпал список категорий на {sum(r["reference"]==r["before"] for r in large["rows"])} фото до и на {sum(r["reference"]==r["after"] for r in large["rows"])} после. Проверка не требует кругов тарелок.</p></section></div>'''
perclass=[]
for food in sorted({i for r in large["rows"] for i in r["reference"]}):
    subset=[r for r in large["rows"] if food in r["reference"]]
    cells=[]
    for field in ("before","after"):
        tp=sum(food in r[field] for r in subset)
        fp=sum(food in r[field] and food not in r["reference"] for r in large["rows"])
        cells.append(f'{tp}/{len(subset)} · +{fp}')
    perclass.append((name[food],*cells))
body+='<section><details><summary>По продуктам на 360 тестовых фото</summary><p>Совпадения из числа фото с этим продуктом и дополнительные срабатывания после знака «+». Один снимок может содержать несколько разных продуктов.</p>'+table(perclass).replace("Показатель","Продукт")+'</details></section>'
body+=f'''<section><h2>Как читать результаты</h2><p>16 фотографий на Pixel входят в 360 тестовых. В мобильной проверке верное название засчитывается только на своей тарелке. Пропущенная тарелка означает пропуск всех продуктов на ней. Эталонные круги размечены вручную. Сопоставление взаимно однозначное, IoU не ниже 0,5. Правило принадлежности к тарелке уточнялось по примерам демо на эмуляторе. Приложение уточняет границы по найденной еде и учитывает объект, когда внутри круга находится больше половины его маски. Строка с ручными кругами позволяет сравнить модели независимо от поиска границ.</p>
<p>На компьютере сравнивались снимки целиком. Для названия требуется 48 пикселей маски из 128 × 128. Эталонные названия взяты из полигонов набора и сопоставлены со словарём FoodLens. Редкие блюда без однозначного соответствия исключены из эталона и расчёта площади. Дополнительные ингредиенты могут отсутствовать в разметке. Средний IoU рассчитан по известным классам еды без фона.</p>
<p>На 24 контрольных фото FoodSeg103 F1 составил {pct(control["before"]["f1"])} до обучения и {pct(control["after"]["f1"])} после. Узкая выборка из столовой не позволяет оценить точность на домашней еде. Масса и калорийность не проверялись.</p></section>
<h2>Сравнение подносов на Pixel</h2><p>Пунктир — круг приложения. Зелёное кольцо — найденная тарелка, оранжевое — пропущенная. В таблице зелёным выделены совпадения. Прочерк означает отсутствие названий.</p>
<input id="raw" type="checkbox"><label for="raw">Скрыть круги</label><input id="errors" type="checkbox"><label for="errors">Только с ошибками после обучения</label>'''
for n,(frame,a,b) in enumerate(zip(photos,before,after),1):
    stats=scores(frame,b)
    ok=stats['auto']==stats['ref'] and stats['found']==stats['plates'] and not stats['autoExtra']+stats['extraCircles']
    filename=frame['file']
    # Share a single embedded image between the two SVGs via a shared CSS property.
    image=img(assets/'unimib'/filename)
    figures=''
    for tag,res in [('До',a),('После',b)]:
        figures+=f'<figure role="img" aria-label="Фото {n}, {tag}">{svg(frame,res)}<figcaption>{tag} · {res["ms"]} мс</figcaption></figure>'
    rows=[];manual=[]
    for i,plate in enumerate(frame['plates']):
        title=str(i+1)+' · '+html.escape(plate['title'])
        truth=set(plate['classes'])-{0}
        if not truth:title+='<br><small>Вне словаря</small>'
        rows.append((title,cell(a,i,truth),cell(b,i,truth)))
        manual.append((title,cell(a,i,truth,True),cell(b,i,truth,True)))
    def extras(rec):
        return ', '.join(name[k] for j,p in enumerate(rec['auto']) if j not in rec['match'] for k in p[3]) or '—'
    if extras(a)!='—' or extras(b)!='—':rows.append(('Вне пар',extras(a),extras(b)))
    body+=f'''<article class="{'perfect' if ok else 'review'}"><div class="grid" style="--photo:url(data:image/jpeg;base64,{image})">{figures}</div><div><small>{filename}</small><h2>Фото {n} · {stats["auto"]} из {stats["ref"]} после</h2>{table(rows).replace("Показатель","Эталон")}<details><summary>С ручными кругами</summary>{table(manual).replace("Показатель","Эталон")}</details></div></article>'''
notice=img(here/'copyrightnoticeUNIMIB2016.pdf')
body+=f'''<footer>UNIMIB2016 © 2017 Imaging and Vision Laboratory. Только для исследований и обучения. <a download="copyrightnoticeUNIMIB2016.pdf" href="data:application/pdf;base64,{notice}">Условия использования</a> · G. Ciocca, P. Napoletano, R. Schettini. <a href="https://doi.org/10.1109/JBHI.2016.2636441">Food recognition: a new dataset, experiments and results</a>, IEEE JBHI, 2017.</footer></body></html>'''
(repo/'builds').mkdir(exist_ok=True)
if emulator:
    body=body.replace("Pixel 6 Pro","Эмулятор Android").replace("· Pixel<","· Эмулятор<").replace("на Pixel","на эмуляторе").replace("GPU 32, два масштаба, порог 35%, IoU 55%","ONNX CPU, один масштаб, порог 39%, IoU 50%")
(repo/'builds'/('FoodLens-'+prefix+'before-after.html')).write_text(body)

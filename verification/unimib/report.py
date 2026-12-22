"""Generate a standalone annotated viewer of the recorded runs. No network or user data."""
import base64
import collections
import html
import json
from pathlib import Path
import statistics

here = Path(__file__).resolve().parent
assets = here.parents[1] / "example/android/app/src/main/assets"
read = lambda name: json.loads((here / (name + ".json")).read_text())
ref, pixel, cpu = map(read, ["plates", "pixel", "cpu"])
names = {int(r[0]):r[1] for r in (s.split("\t") for s in (assets/"foods.tsv").read_text().splitlines())}
def b64(file):
    return base64.b64encode(file.read_bytes()).decode()

def tags(ids,truth):
    return " ".join('<span class="%s">%s</span>' % ("hit" if i in truth else "other",html.escape(names[i])) for i in ids) or "—"

def circle(x,y,r,color,dash=""):
    return f'<circle cx="{x}" cy="{y}" r="{r}" fill="none" stroke="{color}" stroke-width="2" {dash}/>'

assert len(pixel)==len(ref)==len(cpu)==16
totals = collections.Counter()
blocks=[]
for n,(t,p,c) in enumerate(zip(ref,pixel,cpu),1):
    assert t["file"]==p["file"]==c["file"]
    assert len(t["plates"])==len(p["match"])==len(p["manual"])==len(c["crop"])==len(c["whole"])
    used={j for j in p["match"] if j!=-1}
    assert len(used)==sum(j>=0 for j in p["match"])
    svg=rows=""
    totals["rims"]+=len(t["plates"])
    totals["found"]+=len(used)
    totals["extraRims"]+=len(p["auto"])-len(used)
    totals["all"]+=len(used)==len(t["plates"])
    for j,(x,y,r,ids) in enumerate(p["auto"]):
        svg+=circle(360*x,360*y,360*r,"white",'stroke-dasharray="4 3"')
        if j not in used:
            totals["extra"]+=len(ids)
            rows+=f'<tr><td>Лишний круг</td><td>{tags(ids,set())}</td><td>—</td></tr>'
    for i,plate in reversed(list(enumerate(t["plates"]))):
        x,y,r=plate["x"],plate["y"],plate["r"]
        j=p["match"][i]
        truth=set(plate["classes"])-{0}
        other=plate["classes"].count(0)
        totals["unknown"]+=other
        totals["known"]+=len(truth)
        color="#58efc1" if j>=0 else "#ffb353"
        y0=max(13,y-r+8)
        svg+=circle(x,y,r,color)+f'<circle cx="{x}" cy="{y0}" r="11" fill="{color}"/><text x="{x}" y="{y0+5}" font-size="15" font-weight="700" text-anchor="middle">{i+1}</text>'
        auto=p["auto"][j][3] if j>=0 else []
        manual=p["manual"][i]
        for key,ids in [("",auto),("manual",manual),("whole",c["whole"][i]),("crop",c["crop"][i])]:
            totals[key+"hits"]+=len(truth&set(ids))
            totals[key+"extra"]+=len(set(ids)-truth)
        expected=", ".join(names[k] for k in sorted(truth)) or "нет соответствия"
        if other:expected+=f" · вне словаря {other}"
        prediction=tags(auto,truth) if j>=0 else '<em>Круг пропущен</em>'
        rows=f'<tr><td><b>{i+1} · {html.escape(plate["title"])}</b><small>{html.escape(expected)}</small></td><td>{prediction}</td><td>{tags(manual,truth)}</td></tr>'+rows
    filename=t["file"]
    image=b64(assets/"unimib"/filename)
    blocks.append(f'''<article data-missing="{int(len(used)<len(t['plates']))}" data-hit="{int(any(set(a["classes"])&set(b) for a,b in zip(t["plates"],p["manual"])))}">
    <figure><img alt="Поднос {n}" loading="lazy" src="data:image/jpeg;base64,{image}"><svg viewBox="0 0 360 360">{svg}</svg></figure>
    <div><small>{filename} · {p['ms']} мс</small><h2>Фото {n} · Найдено {len(used)} из {len(t['plates'])}</h2>
    <table><thead><tr><th>Тарелка и эталон</th><th>Авто</th><th>Ручной круг</th></tr></thead><tbody>{rows}</tbody></table></div></article>''')

print(totals)
assert (totals['found'],totals['rims'],totals['hits'],totals['known'],totals['extra'],totals['manualhits'])==(15,35,0,36,12,7)
notice=b64(here/"copyrightnoticeUNIMIB2016.pdf")
ms=statistics.median(p["ms"] for p in pixel)
page='''<!doctype html><html lang="ru"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>FoodLens · Тарелки</title>
<style>
*{box-sizing:border-box}body{font:16px/1.48 -apple-system,system-ui,sans-serif;background:#f3f5f7;color:#162531;max-width:1070px;margin:42px auto;padding:0 18px}h1{font-size:clamp(34px,6vw,58px);letter-spacing:-.05em;line-height:1.04;margin:14px 0}h2{font-size:23px;margin:5px 0 16px;letter-spacing:-.03em}p{max-width:82ch}small{color:#516677;display:block;margin-top:3px}article,header{background:white;border-radius:22px;padding:22px;display:grid;grid-template-columns:34% 1fr;gap:26px;margin:14px 0;align-items:center}header{grid-template-columns:repeat(3,1fr);background:#132d36;color:#f2faff}header b{font-size:34px;display:block;color:#86f7d0}figure{position:relative;margin:0;aspect-ratio:1;background:#555;border-radius:14px;overflow:hidden}img,svg{width:100%;height:100%;object-fit:contain;position:absolute;inset:0}table{border-collapse:collapse;width:100%;font-size:15px}th,td{text-align:left;vertical-align:top;padding:10px 6px;border-bottom:1px solid #e8ecf1}th{font-size:13px;color:#516677}td:first-child{width:43%}.hit,.other{display:inline-block;border-radius:6px;padding:2px 6px;margin:1px 0}.hit{background:#d7f6ec;color:#00674b}.other{background:#fff0dd;color:#85480f}em{font-style:normal;color:#845329}a{color:#06685c}label,select{font:inherit;margin:5px 12px 0 0}select{border:1px solid #bbcad3;background:white;border-radius:9px;padding:7px}article[hidden],body.plain svg{display:none}summary{cursor:pointer;font-weight:650}details{margin:18px 0}footer{margin:32px 0;font-size:14px}@media(max-width:740px){article{grid-template-columns:1fr;padding:12px;gap:14px}figure{max-width:450px;width:100%;margin:auto}header{font-size:13px;gap:9px;padding:14px}header b{font-size:22px}table{font-size:13px;overflow-wrap:anywhere;table-layout:fixed}th:first-child{width:40%}th,td{padding:7px 3px}body{margin:18px auto;padding:0 10px}}
</style>
<body><small>FOODLENS 0.8.0　/　PIXEL 6 PRO　/　UNIMIB2016</small>
<h1>Еда на нескольких тарелках</h1>
<p>16 реальных фотографий из столовой. На каждом подносе две или три тарелки. Для совпадения продукт должен получить верное название на своей тарелке.</p>
<header><div><b>15 / 35</b>тарелок найдено</div><div><b>0 / 36</b>продуктов угадано автоматически</div><div><b>7 / 36</b>при ручных границах</div></header>
<p>Модель пропустила 20 тарелок и добавила 5 лишних кругов. 12 автоматических меток не совпали с эталоном. На первом фото модель назвала пасту печеньем. На двенадцатом пропустила обе тарелки, хотя с ручными границами узнала фасоль и пасту.</p>'''
page+=f'''<details><summary>Как проходила проверка</summary>
<p>Из тестовой части взяли каждый пятнадцатый кадр, начиная с первого, и выбрали 16 из 24 с несколькими тарелками. Подписи блюд сверены с UNIMIB2016. Я вручную отметил круги и сопоставил названия со словарём модели. Лазанья и пиццоккери считаются пастой, два класса стручковой фасоли объединены. Вне подсчёта остались {totals['unknown']} позиций без однозначного соответствия. Напитки и еду прямо на подносе не оценивали. Дополнительные ингредиенты могут отсутствовать в эталоне.</p>
<p>Площадь пересечения кругов, делённая на площадь их объединения, должна быть не меньше 0,5. Каждый круг сопоставляется один раз. Если круг пропущен, все его продукты считаются пропущенными. Ручной круг меняет только область подсчёта на тех же масках. Продукты считаются по уникальным классам внутри каждой тарелки. На всех фото вместе лишь {totals["all"]} кадра с полным набором найденных тарелок.</p>
<p>GPU 32, два масштаба, порог 35%, IoU модели 55%. Медиана анализа {ms:g} мс без чтения JPEG. Это небольшая выборка из одной столовой. Масса и калорийность не проверялись.</p>
<p>Дополнительная проверка на компьютере с ONNX CPU и известными кругами дала {totals['wholehits']} из 36 при анализе целых кадров и {totals['crophits']} из 36 при отдельном увеличении каждой тарелки. Число неподтверждённых меток выросло с {totals['wholeextra']} до {totals['cropextra']}. Сравнивать эти две настройки следует внутри CPU-теста, так как декодирование и вычислительный модуль отличаются от телефона.</p></details>'''
page+='''<p>Зелёный ободок означает найденную тарелку, оранжевый — пропущенную. Белый пунктир показывает границы, которые выбрало приложение. Зелёным в таблице выделены совпадения.</p>
<select aria-label="Отбор фотографий" onchange="document.querySelectorAll('article').forEach(el=>el.hidden=!!this.value&amp;&amp;el.dataset[this.value]!='1')"><option value="">Все 16 фото</option><option value="missing">Есть пропуск тарелки</option><option value="hit">Помог ручной круг</option></select>
<label><input type="checkbox" checked onchange="document.body.classList.toggle('plain',!this.checked)"> Показать круги</label>'''
page+=''.join(blocks)+f'''<footer>© 2017 Imaging and Vision Laboratory. Только для исследований и обучения. <a href="data:application/pdf;base64,{notice}" download="copyrightnoticeUNIMIB2016.pdf">Условия использования</a><br>
G. Ciocca, P. Napoletano, R. Schettini. <a href="https://doi.org/10.1109/JBHI.2016.2636441">Food recognition: a new dataset, experiments and results</a>, IEEE JBHI, 2017. <a href="https://www.ivl.disco.unimib.it/activities/food-recognition/">UNIMIB2016</a></footer></body></html>'''
output=here.parents[1]/"builds/UNIMIB2016.html"
output.parent.mkdir(exist_ok=True)
output.write_text(page)

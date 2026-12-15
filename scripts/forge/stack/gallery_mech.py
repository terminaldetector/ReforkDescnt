"""Create the standalone offline gallery from in-game PNGs.

python3 scripts/forge/stack/gallery_mech.py screenshots-folder output-folder [75|76]
"""
from base64 import b64encode
from html import escape
from pathlib import Path
import sys

CARDS = [
    ('citadel-04', 'Citadel', 'Цитадель', 'Действующая станция на собственной дуге Ореола. Оптическая галерея обращена к Земле.'),
    ('sectors', 'Ring', 'Четыре дуги', 'Карта показывает положение пилота, причал Цитадели и три разрушенные станции.'),
    ('course', 'Course', 'Курс на причал', 'Путевая строка над визиром показывает направление и расстояние.'),
    ('swift', 'Swift', 'Стриж', 'Разведывательное шасси с тонкими хвостовыми пластинами и передней камерой.'),
    ('walker', 'Walker', 'Шагомер', 'Версия Create. Над кабиной установлен радар на отдельном вращающемся подшипнике.'),
    ('atlas', 'Atlas', 'Атлас', 'Транспортное шасси с широким входом с кормы. На носу и по бортам видны пластины HyRender.'),
    ('field', 'Flight', 'Полёт у Ореола', 'Собранный механоид в том же мире, что и орбитальная станция.'),
    ('stored', 'Blueprint', 'Ячейка ангара', 'Собственный корпус из ячейки с сохранёнными материалами и профилями панелей.'),
    ('following2', 'Follow', 'Сопровождение', 'После приказа «За мной» мех сократил дистанцию до пилота.'),
]

CARDS76 = [
    ('walker', 'Walker', 'Шагомер', 'Родные материалы Ungravity. Объёмные колени, наклонные опоры и кабина с тёмным стеклом.'),
    ('create', 'Create', 'Вариант Create', 'То же шасси с корпусами и остеклением Create в ангаре.'),
    ('side', 'Profile', 'Профиль', 'Боковой вид с наклонными тягами и раздельными опорами. Колени и плечи собраны из нескольких соседних блоков.'),
    ('field', 'Flight', 'В полёте', 'Вызванный BlockBody рядом с Цитаделью.'),
    ('stored', 'Blueprint', 'Чертёж', 'Сохранённый корпус в первой ячейке ангара.'),
    ('citadel-04', 'Citadel', 'Цитадель', 'Лазер в центре станции обращён к Земле. Ближние блоки и дальняя модель используют одну ось.'),
    ('sectors', 'Ring', 'Сектора', 'Четыре дуги по 78° и четыре равных разрыва по 12°. Цитадель отмечена первым номером.'),
    ('course', 'Course', 'Навигация', 'Курс к причалу с внутренней стороны пояса.'),
]

HEADER = """<!doctype html><html lang="ru"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>Ungravity · Sol 75</title><style>
*{box-sizing:border-box}
body{margin:0;color:#eff6f8;font:16px/1.55 system-ui;background:#050d15}
main{max-width:1190px;padding:clamp(14px,3vw,40px);margin:auto}
header{display:flex;justify-content:space-between;border-top:3px solid #ffb25b;padding-top:14px;color:#78e4ee;font:600 13px monospace;letter-spacing:.08em}
h1{font-size:clamp(30px,5vw,52px);margin:.52em 0 .15em;line-height:1.1}
p{color:#b5ccd6;margin:.3em 0}
nav{display:flex;flex-wrap:wrap;gap:6px;margin:1.55em 0}
button{background:#122530;color:#dcebf1;font:inherit;cursor:pointer;border:1px solid #25414c;padding:.45em .95em}
button[aria-pressed=true]{color:#70f5de;background:#0c4040;border-color:#63e6df}
button:hover{color:#ffb25b}
img{width:100%;display:block}
figure{margin:0}
figcaption{padding:.95em 0 0;display:flex;gap:18px;align-items:baseline}
b{font:18px monospace;color:#ffbd68;white-space:nowrap}
footer{border-top:1px solid #25414c;margin:1.4em 0 0;padding-top:.65em;color:#87a7b6;font-size:14px}
 </style><main><header><span>UNGRAVITY / SOL 75</span><span>NEOFORGE 1.21.1</span></header><h1>Ореол и механоиды</h1><p>Кадры из игры · масштаб Extreme · 1120 × 660</p><nav>"""

FOOTER = """<footer>Листайте стрелками ← → или выбирайте кадр сверху. Для карты нажмите Ctrl + Tab + H в полёте. Ангар открывается ПКМ в творческом режиме.</footer></main>
<script>
const items=[...document.querySelectorAll('figure')],buttons=[...document.querySelectorAll('button')];
let n=0;
function show(i){n=(i+items.length)%items.length;items.forEach((item,j)=>{item.hidden=j!==n;buttons[j].setAttribute('aria-pressed',j===n)})}
buttons.forEach((b,i)=>b.onclick=()=>show(i));
window.onkeydown=e=>{if(e.key==='ArrowRight')show(n+1);if(e.key==='ArrowLeft')show(n-1)}</script></html>"""


def gallery(game, output, sol="75"):
    cards = {"75": CARDS, "76": CARDS76}[sol]
    header = HEADER.replace("Sol 75", f"Sol {sol}").replace("SOL 75", f"SOL {sol}")
    output.mkdir(parents=True, exist_ok=True)
    buttons, frames = [], []
    for i, (name, slug, title, description) in enumerate(cards):
        png = (game / (name + ".png")).read_bytes()
        (output / f"Sol{sol}-{slug}.png").write_bytes(png)
        title = escape(title)
        pressed = "true" if i == 0 else "false"
        hidden = "" if i == 0 else " hidden"
        buttons.append(f'<button aria-pressed="{pressed}">{title}</button>')
        frames.append(
            f'<figure{hidden}><img alt="{title}" src="data:image/png;base64,{b64encode(png).decode()}">'
            f'<figcaption><b>{i+1:02d} / {len(cards):02d}</b>{escape(description)}</figcaption></figure>'
        )
    page = [header, *buttons, "</nav>", *frames, FOOTER]
    (output / f"Sol{sol}-Gallery.html").write_text("\n".join(page), encoding="utf-8")


if __name__ == "__main__":
    gallery(Path(sys.argv[1]), Path(sys.argv[2]), *sys.argv[3:])

"""Builds the Assignment 2 report (Word) from the project's real files and saved runs.

Usage: python tools/build_report.py
Numbers (test counts, rule count, comparison results) are read from evidence/ and
the source, not retyped. Output: ../../Assignment 2/<name>.docx
"""
import json
import re
from pathlib import Path

from docx import Document
from docx.enum.section import WD_SECTION
from docx.enum.table import WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH, WD_BREAK
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Inches, Pt, RGBColor
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
EV = ROOT / 'evidence'
UML = ROOT / 'docs' / 'uml'
SCREENS = EV / 'screens'
OUT = ROOT.parents[1] / 'Assignment 2' / 'Assignment 2 - Mimir Policy Language - SE-314.docx'

FONT, CODE_FONT = 'Times New Roman', 'Consolas'
FIG = [0]
TAB = [0]

# ---------------------------------------------------------------- facts from evidence and source
green = (EV / '04-green-full-suite.txt').read_text(encoding='utf-8')


def summary(key):
    return int(re.search(r'\[\s+(\d+) ' + key + r'\s+\]', green).group(1))


TOTAL = summary('tests found')
assert summary('tests successful') == TOTAL and summary('tests failed') == 0


def count_tests(cls):
    block = green.split(cls)[1]
    stop = re.search(r'\n\| [+\']-- \w+Test', block)
    return len(re.findall(r'\(\) \[OK\]', block[:stop.start()] if stop else block))


LOADER_TESTS, EVAL_TESTS = count_tests('PolicyLoaderTest'), count_tests('EvaluatorTest')
policy_src = (ROOT / 'policies' / 'default.mimir').read_text(encoding='utf-8')
RULES = [l for l in policy_src.splitlines() if l.startswith('RULE ')]
assert len(RULES) == 10
POLICY_BODY = policy_src.splitlines()[policy_src.splitlines().index(RULES[0]) - 1:]
assert max(len(l) for l in POLICY_BODY) <= 84
compare = [l.split() for l in (EV / '06-policy-comparison.txt').read_text(encoding='utf-8-sig').splitlines()[1:4]]
grammar = (ROOT / 'grammar' / 'Mimir.g4').read_text(encoding='utf-8')

doc = Document()
sec = doc.sections[0]
sec.left_margin = sec.right_margin = Inches(1)
sec.top_margin = sec.bottom_margin = Inches(0.9)
normal = doc.styles['Normal']
normal.font.name = FONT
normal.element.rPr.rFonts.set(qn('w:eastAsia'), FONT)
normal.font.size = Pt(11)


# ---------------------------------------------------------------- helpers
def set_font(run, name=FONT, size=11, bold=None, italic=None):
    run.font.name = name
    run._element.get_or_add_rPr().get_or_add_rFonts().set(qn('w:eastAsia'), name)
    run.font.size = Pt(size)
    run.font.color.rgb = RGBColor(0, 0, 0)
    if bold is not None:
        run.bold = bold
    if italic is not None:
        run.italic = italic


def para(text='', center=False, size=11, bold=False, after=8, before=0):
    p = doc.add_paragraph()
    p.alignment = WD_ALIGN_PARAGRAPH.CENTER if center else WD_ALIGN_PARAGRAPH.JUSTIFY
    p.paragraph_format.space_after = Pt(after)
    p.paragraph_format.space_before = Pt(before)
    p.paragraph_format.line_spacing = 1.15
    if text:
        rich(p, text, size, bold)
    return p


def rich(p, text, size, bold=False):
    """Text with `code` spans in Consolas and **bold** spans."""
    for i, part in enumerate(text.split('`')):
        if not part:
            continue
        if i % 2:
            set_font(p.add_run(part), CODE_FONT, size - 1)
            continue
        for j, piece in enumerate(part.split('**')):
            if piece:
                set_font(p.add_run(piece), size=size, bold=bold or j % 2 == 1)


def heading(text):
    p = doc.add_paragraph()
    p.paragraph_format.space_before = Pt(18)
    p.paragraph_format.space_after = Pt(8)
    p.paragraph_format.keep_with_next = True
    set_font(p.add_run(text), size=14, bold=True)


def subheading(text):
    p = doc.add_paragraph()
    p.paragraph_format.space_before = Pt(10)
    p.paragraph_format.space_after = Pt(5)
    p.paragraph_format.keep_with_next = True
    set_font(p.add_run(text), size=12, bold=True)


def bullets(items):
    for item in items:
        p = doc.add_paragraph(style='List Bullet')
        p.paragraph_format.space_after = Pt(3)
        p.paragraph_format.line_spacing = 1.15
        rich(p, item, 11)
    doc.paragraphs[-1].paragraph_format.space_after = Pt(9)


def borders(tbl, color='808080', inside=True):
    tbl_pr = tbl._tbl.tblPr
    b = OxmlElement('w:tblBorders')
    for side in ('top', 'left', 'bottom', 'right') + (('insideH', 'insideV') if inside else ()):
        el = OxmlElement(f'w:{side}')
        el.set(qn('w:val'), 'single')
        el.set(qn('w:sz'), '4' if color != '000000' else '8')
        el.set(qn('w:space'), '0')
        el.set(qn('w:color'), color)
        b.append(el)
    tbl_pr.append(b)
    mar = OxmlElement('w:tblCellMar')
    for edge, size in (('top', 60), ('left', 110), ('bottom', 60), ('right', 110)):
        el = OxmlElement(f'w:{edge}')
        el.set(qn('w:w'), str(size))
        el.set(qn('w:type'), 'dxa')
        mar.append(el)
    tbl_pr.append(mar)


def shade(cell, fill):
    shd = OxmlElement('w:shd')
    shd.set(qn('w:val'), 'clear')
    shd.set(qn('w:color'), 'auto')
    shd.set(qn('w:fill'), fill)
    cell._tc.get_or_add_tcPr().append(shd)


def table(header, rows, widths, caption=None, size=11):
    if caption:
        TAB[0] += 1
        c = doc.add_paragraph()
        c.paragraph_format.space_after = Pt(4)
        c.paragraph_format.keep_with_next = True
        set_font(c.add_run(f'Table {TAB[0]}. '), size=9.5, bold=True)
        set_font(c.add_run(caption.replace('`', '')), size=9.5, italic=True)
    tbl = doc.add_table(rows=1 + len(rows), cols=len(header))
    tbl.alignment = WD_TABLE_ALIGNMENT.CENTER
    tbl.autofit = False
    borders(tbl)
    for r, values in enumerate([header] + rows):
        for c, value in enumerate(values):
            cell = tbl.cell(r, c)
            cell.width = Inches(widths[c])
            p = cell.paragraphs[0]
            p.paragraph_format.space_after = Pt(0)
            p.paragraph_format.line_spacing = 1.05
            # keep the header row with the first body row so it never sits alone at a page foot
            p.paragraph_format.keep_with_next = r == 0
            if r == 0:
                set_font(p.add_run(value), size=size, bold=True)
                shade(cell, 'E7E9EC')
            else:
                rich(p, value, size)
        tr_pr = tbl.rows[r]._tr.get_or_add_trPr()
        tr_pr.append(OxmlElement('w:cantSplit'))
        if r == 0:
            tr_pr.append(OxmlElement('w:tblHeader'))
    for i, w in enumerate(widths):
        tbl.columns[i].width = Inches(w)
    para(after=4)
    return tbl


def code_block(lines, size=9):
    tbl = doc.add_table(rows=1, cols=1)
    tbl.alignment = WD_TABLE_ALIGNMENT.CENTER
    borders(tbl, '000000', inside=False)
    cell = tbl.cell(0, 0)
    cell.width = Inches(6.5)
    p = cell.paragraphs[0]
    p.paragraph_format.space_after = Pt(0)
    p.paragraph_format.line_spacing = 1.0
    for i, line in enumerate(lines):
        run = p.add_run(line)
        set_font(run, CODE_FONT, size)
        if i < len(lines) - 1:
            run.add_break()
    tbl.rows[0]._tr.get_or_add_trPr().append(OxmlElement('w:cantSplit'))
    para(after=6)


def figure(path, caption, width=6.5, max_height=8.0):
    FIG[0] += 1
    w, h = Image.open(path).size
    width = min(width, max_height * w / h)
    p = doc.add_paragraph()
    p.alignment = WD_ALIGN_PARAGRAPH.CENTER
    p.paragraph_format.space_before = Pt(6)
    p.paragraph_format.space_after = Pt(3)
    p.paragraph_format.keep_with_next = True
    p.add_run().add_picture(str(path), width=Inches(width))
    c = doc.add_paragraph()
    c.alignment = WD_ALIGN_PARAGRAPH.CENTER
    c.paragraph_format.space_after = Pt(12)
    set_font(c.add_run(f'Figure {FIG[0]}. '), size=9.5, bold=True)
    set_font(c.add_run(caption.replace('`', '')), size=9.5, italic=True)
    return FIG[0]


def grammar_excerpt(start, end):
    lines = grammar.splitlines()
    s = next(i for i, l in enumerate(lines) if l.startswith(start))
    e = next(i for i, l in enumerate(lines) if i > s and l.startswith(end))
    return lines[s:e]


# ---------------------------------------------------------------- cover
for text, size, bold, after in (('National University of Sciences & Technology', 14, True, 2),
                                ('School of Electrical Engineering and Computer Science', 12, False, 2),
                                ('Department of Computing', 12, False, 30),
                                ('SE-314: Software Construction', 16, True, 6),
                                ('Assignment # 2', 15, True, 18),
                                ('Mímir Policy Language', 20, True, 4),
                                ('A little language for irrigation control, built for the semester project', 12, False, 30)):
    para(text, center=True, size=size, bold=bold, after=after)
cover = doc.add_table(rows=4, cols=2)
cover.alignment = WD_TABLE_ALIGNMENT.CENTER
borders(cover)
for r, (k, v) in enumerate((('CLO-2', 'Apply patterns, frameworks, and techniques for Software Construction'),
                            ('Instructor', 'Dr. Sidra Sultana'), ('Class', 'BESE 15A'), ('Report date', '4 December 2026'))):
    cover.cell(r, 0).width, cover.cell(r, 1).width = Inches(1.5), Inches(4.3)
    set_font(cover.cell(r, 0).paragraphs[0].add_run(k), bold=True)
    set_font(cover.cell(r, 1).paragraphs[0].add_run(v))
    shade(cover.cell(r, 0), 'E7E9EC')
para(after=24)
para('Team members', center=True, bold=True, after=6)
# Team names and IDs live in tools/team.json, which is kept out of version control:
# [["Name", "CMS ID"], ...]. Without it the rows are left blank to fill in by hand.
TEAM_FILE = ROOT / 'tools' / 'team.json'
members = json.loads(TEAM_FILE.read_text(encoding='utf-8')) if TEAM_FILE.exists() else []
members = (members + [['', '']] * 3)[:3]
team = doc.add_table(rows=4, cols=2)
team.alignment = WD_TABLE_ALIGNMENT.CENTER
borders(team)
for r, (n, c) in enumerate([('Name', 'CMS ID')] + [tuple(m) for m in members]):
    team.cell(r, 0).width, team.cell(r, 1).width = Inches(3.6), Inches(1.6)
    set_font(team.cell(r, 0).paragraphs[0].add_run(n), bold=r == 0)
    set_font(team.cell(r, 1).paragraphs[0].add_run(c), bold=r == 0)
    if r == 0:
        shade(team.cell(r, 0), 'E7E9EC')
        shade(team.cell(r, 1), 'E7E9EC')
doc.add_paragraph().add_run().add_break(WD_BREAK.PAGE)

# ---------------------------------------------------------------- 1. introduction
heading('1. Objective')
para('The assignment asks for at least ten rules written in the little language of our semester project. '
     'Our project is a Java implementation of the deterministic core of **Mímir** (Liu, Zhang, Dong and Cao, '
     '"Physics-Grounded LLM Agents for Long-Horizon Irrigation Control", arXiv 2610.02038). The paper has an LLM '
     'propose a daily irrigation depth and plain code check it against a soil-water model. We replace the LLM '
     'proposer with a small external language: farm operators write irrigation policies as rules, and the '
     'system parses, checks and runs them.')
para('This report covers the three construction components named in the handout: the **syntax and grammar** '
     'of the language, its **representation** as an abstract syntax tree, and its **semantics**, meaning how a '
     'rule is evaluated and how its result is used. It then lists the ten rules, explains how bad input is '
     'handled, and shows the tests and runs that check all of this.')

heading('2. Why a little language fits this domain')
para('The handout says to build a little language for "repeated domain rules or configurations where declarative '
     'specs shine". Irrigation is a clear case. Every day, every field zone gets the same kind of decision, and '
     'agronomic advice is already written as rules: "refill to field capacity once half the available water is '
     'used", "hold off if rain is forecast", "protect the crop while it flowers". A policy file lets an '
     'operator change these rules without touching Java code. It also keeps the rules short enough to review '
     'at a glance.')
para('The language is deliberately small. A rule can only **propose** a depth of water; it cannot run code, loop, '
     'or define variables. The decision engine owns the physics. It repairs each proposal against the water '
     'balance, simulates the next 24 hours, picks the best candidate, and clamps it to the feasible interval '
     '[0, room]. So no rule, however badly written, can make the system overwater a field. This split between '
     'proposing and deciding is the main idea of the Mímir paper.')

# ---------------------------------------------------------------- 3. syntax
heading('3. Syntax and grammar')
para('The language is an **external** DSL: it has its own lexer and parser, generated by ANTLR 4.9.3 from '
     '`grammar/Mimir.g4`. A policy is a list of rules, and each rule has this shape:')
code_block(['RULE <name> WHEN <condition> THEN <action> {, <action>} [PRIORITY 1..10]'], size=9.5)
para('The excerpt below is the heart of the grammar. Conditions are split into layers so the precedence is '
     '`NOT` > `AND` > `OR`. The `BETWEEN … AND …` range test sits in the lowest layer (`atom`), so its own `AND` is '
     'consumed there and is never mistaken for a logical AND. Arithmetic uses ANTLR\'s left-recursive rules, with '
     'unary minus first, then `*` and `/`, then `+` and `-`.')
code_block(grammar_excerpt('rule_', 'unit'), size=8.5)
subheading('Vocabulary')
para('We chose the words of the language so that a rule reads like a note a farmer would write. The '
     'keywords are `RULE`, `WHEN`, `THEN`, `AND`, `OR`, `NOT`, `BETWEEN`, `TO` and `PRIORITY`. A rule may be '
     'named with a plain word or with a title in quotes, such as `RULE "Rain on the way"`. Rules can read '
     'eleven variables. Each numeric variable has a unit, so the checker can catch mistakes like comparing a '
     'percentage with millimetres. The last column gives the symbol the Mímir paper uses for the same quantity.')
table(['Word', 'Unit', 'Meaning', 'Paper'], [
    ['`soil`', 'mm', 'Water held in the 600 mm root zone', 'S'],
    ['`full`, `wilting`', 'mm', 'Field capacity and wilting point of the soil (180 and 90 mm for our loam)',
     'fc, wp'],
    ['`dryness`', '%', 'Share of plant-available water already used: (full − soil) / (full − wilting) × 100',
     'depletion'],
    ['`room`', 'mm', 'Most water the soil can take today without going past full, after forecast rain',
     'imax'],
    ['`demand`', 'mm', 'Water the crop used over the last 24 h (evapotranspiration)', 'ET'],
    ['`used`', 'mm', 'Water the crop used since the last watering', 'ET since last'],
    ['`forecast`', 'mm', 'Rain expected over the next 24 h (persistence forecast)', 'rain'],
    ['`elapsed`', 'h', 'Hours since water was last applied', '—'],
    ['`moisture`', '—', 'Raw soil-moisture reading (m³/m³), passed on as received so faults can be detected',
     'θ'],
    ['`stage`', 'label', 'Crop stage: `seedling`, `growing`, `flowering` or `ripening`', 'stage'],
], [1.35, 0.5, 3.75, 0.9], caption='The words a rule may read.')
para('There are four actions. `water TO <level>` fills the soil up to `full`, `wilting` or `soil`, and '
     '`water <depth>` asks for a depth in mm. `hold` asks for no water today. `failsafe` hands the day to the '
     'automatic safe controller, and `warn "<text>"` raises a warning for the operator. Comments start '
     'with `#`.')

# ---------------------------------------------------------------- 4. the ten rules
heading('4. The ten rules')
para('`policies/default.mimir` holds the ten rules. Two of them are the baseline controllers the Mímir paper '
     'compares against, MAD-50 and ET-Replace, each written as one line.')
code_block(POLICY_BODY, size=9)
table(['Rule', 'Fires when', 'Proposes', 'Why'], [
    ['Half dry, fill it up', 'Dryness ≥ 50 %', 'Fill to full', 'The paper\'s MAD-50 baseline'],
    ['Daily top-up', '24 h since last watering', 'Water used since then', 'The paper\'s ET-Replace baseline'],
    ['Wilting guard', 'Soil ≤ wilting + 5 mm', 'Fill to full, priority 1', 'Safety: keep the crop alive'],
    ['Rain on the way', 'Forecast ≥ 10 mm', 'Hold', 'Save water before rain'],
    ['Already full', 'Soil ≥ 90 % of full', 'Hold', 'Avoid drainage losses'],
    ['Flood warning', 'Forecast > 25 mm', 'Hold + warn', 'Warn the operator of a storm'],
    ['Hot day in bloom', 'Demand > 6 mm while flowering', 'Demand + 2 mm', 'Protect the most sensitive stage'],
    ['Young plants', 'Seedling, dryness ≥ 30 %', '5 mm', 'Light, frequent watering for seedlings'],
    ['End of season', 'Ripening, dryness ≥ 40 %', 'Half of demand', 'Save water before harvest'],
    ['Sensor check', 'Moisture outside [0, 0.6]', 'Failsafe + warn, priority 1', 'Distrust a broken sensor'],
], [1.4, 1.75, 1.5, 1.85], caption='What each rule does.')
para('Together the rules use every feature of the language: comparisons, `AND`, `NOT`, `BETWEEN`, arithmetic '
     '(`wilting + 5 mm`, `0.9 * full`, `0.5 * demand`), units, category tests, fill targets, several actions in one rule, '
     'priorities and comments.')

# ---------------------------------------------------------------- 5. representation
heading('5. Representation: the abstract syntax tree')
para('Parsing produces an ANTLR parse tree, which `AstBuilder` (an ANTLR visitor) turns into our own AST. The '
     'AST has three class hierarchies, `Expr`, `Condition` and `Action`, held together by `Rule` and `Policy` '
     '(Figure 1). Every node is immutable. Lists are copied when a node is created and handed out as '
     'unmodifiable views, so a caller cannot change a loaded policy. Each hierarchy has its own '
     '`Visitor<R>` interface. The semantic checker and the evaluator are both written as visitors, so adding a '
     'new operation does not touch the node classes.')
figure(UML / '1-ast-class-diagram.png', 'Class diagram of the AST (package mimir.dsl). Action is the command '
       'hierarchy a rule can issue.')
para('The Java class names describe the engine\'s side of each action: `water TO` and `water` build '
     '`IrrigateTo` and `IrrigateAmount`, `hold` builds `Skip`, `failsafe` builds `Fallback`, and `warn` builds '
     '`Alert`.')
para('Each node prints itself as an S-expression, which makes the tree easy to see and to test. For example, '
     '`demand + 2 * 3 > 1` becomes `(> (+ demand (* 2 3)) 1)`, and `NOT moisture BETWEEN 0 AND 0.6` becomes '
     '`(not (between moisture 0 0.6))`. Section 1 of Figure 3 shows the AST of all ten rules.')

# ---------------------------------------------------------------- 6. parsing pipeline and errors
heading('6. Parsing, checking and error recovery')
para('Figure 2 shows the path from source text to a usable policy. `PolicyLoader` lexes the whole file once, then '
     'splits the token stream at every `RULE` keyword and parses each piece on its own, using the grammar\'s '
     '`singleRule` entry point. This way a broken rule can never swallow or corrupt its neighbours. Each clean '
     'piece is built into an AST and passed through `SemanticChecker`, which checks it against the variable '
     'catalogue.')
figure(UML / '2-language-pipeline.png', 'From source text to an evaluated rule.')
para('Problems are collected as `Diagnostic` objects (kind, line, column, message) instead of being printed by '
     'ANTLR. A rule with any problem is left out, and every other rule still loads. The checker reports:')
bullets(['unknown variables, listing the known ones;',
         'unit mismatches, for example `dryness >= 50 mm`;',
         'a category label that does not exist (`stage = summer`), or a category compared as a number;',
         '`water TO` a value that is not a water level, or a watering depth that is not in mm;',
         'duplicate or empty rule names, a `PRIORITY` outside 1–10 or not a whole number, and an empty warning.'])
f3 = figure(SCREENS / 'a-parse-and-recovery.png',
            'Console output: the ten rules parsed into ASTs (section 1), and `broken.mimir` with four broken rules '
            '(section 2). Two syntax errors and two semantic errors are reported with line and column; the two '
            'valid rules still load.')

# ---------------------------------------------------------------- 7. semantics
heading('7. Semantics and evaluation')
para('`Evaluator` interprets a policy against one snapshot of a zone (`EvalContext`). The rules of evaluation are:')
bullets(['every rule is evaluated on its own, in file order, and each one that fires produces a `Firing` with its '
         'evaluated directives;',
         'arithmetic is ordinary floating point, and division by zero gives NaN;',
         'a comparison involving NaN or infinity is **false**, so a broken reading never makes a rule fire by '
         'accident; `NOT` of it is true, which is how "Sensor check" catches a dead sensor;',
         '`BETWEEN` includes both ends, and `50 %` means 50, on the same 0–100 scale as `dryness`;',
         '`water TO full` proposes `full − soil`.'])
para('Evaluation is structural recursion over the AST. Every recursive call is on a strict sub-tree of a finite, '
     'acyclic tree, so evaluation always terminates.')
subheading('When several rules fire')
para('`DslProposer` turns the firings into one proposal. Every warning is kept. If any fired rule says `failsafe`, '
     'that wins over all other suggestions, because a safety signal outranks everything else. Otherwise only the '
     'most important tier (the lowest `PRIORITY` number) contributes anchor depths, and `hold` counts as 0 mm. '
     'The decision engine then repairs each anchor against the water balance (at most three rounds, written as '
     'bounded recursion), simulates candidates around it, and picks the one with the fewest physical violations, '
     'then the lowest cost. Figure 4 shows the ten rules evaluated on five sample days.')
figure(SCREENS / 'b-evaluate.png', 'Console output: which rules fire on five sample zone-days, and what each '
       'one proposes. On the last day the sensor rule asks for the failsafe and raises a warning.')
figure(UML / '5-sequence-zone-day.png', 'Where the language runs inside the system: one zone-day, from telemetry '
       'to the gated decision.', max_height=7.4)

# ---------------------------------------------------------------- 8. testing
heading('8. Testing')
para(f'Tests were written before each part was implemented, using JUnit 5 and input partitions listed at the top '
     f'of each test class. The language has {LOADER_TESTS + EVAL_TESTS} tests: {LOADER_TESTS} for parsing, AST '
     f'shape, error recovery and semantic checks (`PolicyLoaderTest`), and {EVAL_TESTS} for evaluation '
     f'(`EvaluatorTest`). The whole project has {TOTAL} tests, all passing, with Java assertions enabled so every '
     f'`checkRep()` runs.')
table(['Area', 'Partitions tested'], [
    ['Source text', 'empty; comments only; valid rules; syntax error; lexer error (`@`); semantic error'],
    ['Error position', 'first rule, middle rule and last rule broken; the remaining rules must still load'],
    ['Conditions', 'compare; BETWEEN; category; NOT; AND; OR; grouped; mixed precedence such as '
                   '`x BETWEEN 1 AND 2 AND y > 3`'],
    ['Expressions', 'number with and without unit; variable; `*` before `+`; parentheses; unary minus; '
                    'division by zero'],
    ['Priority', 'absent (defaults to 10); 1; 10; 0 and 11 (rejected); 2.5 (rejected)'],
    ['Rule names', 'plain word; title in quotes; empty title (rejected)'],
    ['Each of the ten rules', 'one input just inside and one just outside its condition, e.g. dryness 49.9 % '
                              'and 50 % for "Half dry, fill it up", moisture 0.6 and 0.61 for "Sensor check"'],
], [1.5, 5.0], caption='Input partitions for the language tests.')
figure(SCREENS / 'c-dsl-tests.png', f'Console output (excerpt): the two language test classes and the summary of '
       f'the full run, {TOTAL} of {TOTAL} passing.', max_height=7.0)

# ---------------------------------------------------------------- 9. result in the system
heading('9. The rules in the running system')
para('The same policy drives the semester project\'s simulator. There, four field zones each run on their own '
     'thread for a 90-day season, sharing one water supply. Table 4 compares the full ten-rule policy with the '
     'two paper baselines written as single rules. All three runs use the same synthetic weather, soil and '
     'engine; only the rules differ. Cost is water used plus twice the crop stress plus drainage, all in mm.')
table(['Policy', 'Water (mm)', 'Drainage (mm)', 'Stress (mm-days)', 'Cost'],
      [[f'`{r[0]}`', r[1], r[2], r[3], r[5]] for r in compare], [1.5, 1.1, 1.2, 1.4, 1.0],
      caption='Season results, 4 zones × 90 days (from `evidence/06-policy-comparison.txt`).')
para(f'The ten-rule policy uses about the same water as the baselines but much less of it is wasted or applied '
     f'at the wrong time, so its cost is {float(compare[0][5]):,.0f} against {float(compare[1][5]):,.0f} for MAD-50 '
     f'and {float(compare[2][5]):,.0f} for ET-Replace. These numbers come from synthetic weather, not the '
     f'paper\'s field data, so they show the language working end to end rather than a result about real farms.')

# ---------------------------------------------------------------- 10. benefits and trade-offs
heading('10. Benefits and trade-offs')
table(['', 'In this project'], [
    ['Benefit: readability', 'Each agronomic rule is one line an operator can read and check against advice.'],
    ['Benefit: faster change', 'New rules or thresholds need no Java change and no rebuild; the paper\'s two '
                               'baselines are one line each.'],
    ['Benefit: fewer errors', 'Unknown names, wrong units and bad priorities are caught at load time with a line '
                              'and column, not inside a worker thread at run time.'],
    ['Trade-off: tooling cost', f'A grammar, AST, checker, evaluator and {LOADER_TESTS + EVAL_TESTS} language tests had to be built first.'],
    ['Trade-off: learning curve', 'Users must learn the eleven words, the units and what PRIORITY means.'],
    ['Trade-off: language creep', 'We kept loops, functions and variables out on purpose; rules only propose, '
                                  'and the engine decides.'],
], [1.9, 4.6], caption='The handout\'s benefits and trade-offs, applied to the Mímir language.')

subheading('Editor support')
para('To make the language pleasant to write, we added a small VS Code extension in `editor/vscode-mimir`. It '
     'gives every kind of word its own colour: keywords, logic, rule titles, actions, field readings, crop '
     'stages, numbers with units, warning text and comments (Figure 7). Words the language does not know, such '
     'as `humidity`, stay uncoloured, and characters it does not allow, such as `@`, show in red, so many '
     'mistakes are visible before the checker runs. The colours come from the editor theme, so it works in '
     'light and dark themes alike.')
figure(SCREENS / 'e-highlighter.png', 'default.mimir and broken.mimir in VS Code with the Mímir extension '
       '(Dark+ theme). Note the unknown word humidity left plain and the stray @ in red.', width=5.6)

# ---------------------------------------------------------------- 11. conclusion
heading('11. Conclusion')
para('We designed and built an external little language for irrigation policy, with an ANTLR grammar, an '
     'immutable AST walked by visitors, semantic checks with units, per-rule error recovery and an interpreter '
     'with defined behaviour for broken readings. The ten rules in `default.mimir` load cleanly, fire exactly at '
     'their boundaries in the tests, and drive the multi-threaded simulator of the semester project. All '
     f'{TOTAL} tests pass.')
subheading('Submitted files')
bullets(['this report;',
         '`Assignment 2 - Mimir - Code.zip`: grammar, policies, Java source and tests, the build script '
                    '(`run.ps1`), libraries, the VS Code extension, documentation (assumptions, webhook contract, bug log, UML) and the saved '
                    'run outputs.'])

props = doc.core_properties
props.author = props.last_modified_by = 'Sheikh Abdullah Bin Zahid'
props.title = 'Assignment 2 - Mimir Policy Language'
props.comments = ''
OUT.parent.mkdir(parents=True, exist_ok=True)
doc.save(OUT)
print('wrote', OUT, 'figures', FIG[0], 'tables', TAB[0])

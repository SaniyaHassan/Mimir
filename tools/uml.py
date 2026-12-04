"""Draws the Mimir UML diagrams (class and sequence) as PNG files with Pillow.

Usage: python tools/uml.py            writes docs/uml/*.png

Layout is given by hand (top-left corner of each class box). Connectors are
orthogonal elbows; arrowheads follow UML: hollow triangle = generalization,
dashed + hollow triangle = realization, open arrow = association,
dashed open arrow = dependency, filled diamond = composition.
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

OUT = Path(__file__).resolve().parents[1] / 'docs' / 'uml'
S = 2  # supersampling factor for crisp lines
FONT = r'C:\Windows\Fonts\arial.ttf'
FONT_B = r'C:\Windows\Fonts\arialbd.ttf'
FONT_I = r'C:\Windows\Fonts\ariali.ttf'
MONO = r'C:\Windows\Fonts\consola.ttf'
INK = (20, 20, 20)
HEAD = (226, 236, 240)
NOTE = (255, 250, 220)
PAD = 7


def f(path, size):
    return ImageFont.truetype(path, size * S)


class Box:
    def __init__(self, name, x, y, fields=(), methods=(), stereo=None, abstract=False, fill=HEAD):
        self.name, self.x, self.y = name, x * S, y * S
        self.fields, self.methods, self.stereo, self.abstract, self.fill = list(fields), list(methods), stereo, abstract, fill
        self.title_font = f(FONT_I if abstract else FONT_B, 13)
        self.member_font = f(MONO, 11)
        self.stereo_font = f(FONT, 11)
        widths = [self.title_font.getlength(name)]
        if stereo:
            widths.append(self.stereo_font.getlength('\u00ab' + stereo + '\u00bb'))
        widths += [self.member_font.getlength(m) for m in self.fields + self.methods]
        self.w = int(max(widths) + 2 * PAD * S)
        self.line = int(15 * S)
        self.head_h = int((22 + (14 if stereo else 0)) * S)
        self.fh = len(self.fields) * self.line + (PAD * S if self.fields else 0)
        self.mh = len(self.methods) * self.line + (PAD * S if self.methods else 0)
        self.h = self.head_h + (self.fh if self.fields or self.methods else 0) + (self.mh if self.methods else 0)
        if not self.fields and not self.methods:
            self.h = self.head_h

    @property
    def cx(self):
        return self.x + self.w // 2

    @property
    def cy(self):
        return self.y + self.h // 2

    def draw(self, d):
        d.rectangle([self.x, self.y, self.x + self.w, self.y + self.h], fill=(255, 255, 255), outline=INK, width=S)
        d.rectangle([self.x, self.y, self.x + self.w, self.y + self.head_h], fill=self.fill, outline=INK, width=S)
        y = self.y + 4 * S
        if self.stereo:
            t = '\u00ab' + self.stereo + '\u00bb'
            d.text((self.cx - self.stereo_font.getlength(t) / 2, y), t, font=self.stereo_font, fill=INK)
            y += 14 * S
        d.text((self.cx - self.title_font.getlength(self.name) / 2, y), self.name, font=self.title_font, fill=INK)
        y = self.y + self.head_h
        if self.fields or self.methods:
            yy = y + PAD * S // 2
            for m in self.fields:
                d.text((self.x + PAD * S, yy), m, font=self.member_font, fill=INK)
                yy += self.line
            y += self.fh
            d.line([self.x, y, self.x + self.w, y], fill=INK, width=S)
            yy = y + PAD * S // 2
            for m in self.methods:
                d.text((self.x + PAD * S, yy), m, font=self.member_font, fill=INK)
                yy += self.line


def arrowhead(d, tip, frm, kind):
    import math
    ang = math.atan2(tip[1] - frm[1], tip[0] - frm[0])
    L, W = 13 * S, 7 * S
    bx, by = tip[0] - L * math.cos(ang), tip[1] - L * math.sin(ang)
    left = (bx + W * math.sin(ang), by - W * math.cos(ang))
    right = (bx - W * math.sin(ang), by + W * math.cos(ang))
    if kind in ('inherit', 'realize'):
        d.polygon([tip, left, right], fill=(255, 255, 255), outline=INK)
        d.line([tip, left, right, tip], fill=INK, width=S)
        return (bx, by)
    if kind == 'compose':
        back = (tip[0] - 2 * L * math.cos(ang), tip[1] - 2 * L * math.sin(ang))
        d.polygon([tip, left, back, right], fill=INK)
        return back
    d.line([left, tip, right], fill=INK, width=S)
    return tip


def dashed(d, a, b, dash=7):
    import math
    length = math.hypot(b[0] - a[0], b[1] - a[1])
    if length == 0:
        return
    n = int(length / (dash * S))
    for i in range(0, n, 2):
        p = (a[0] + (b[0] - a[0]) * i / n, a[1] + (b[1] - a[1]) * i / n)
        q = (a[0] + (b[0] - a[0]) * min(i + 1, n) / n, a[1] + (b[1] - a[1]) * min(i + 1, n) / n)
        d.line([p, q], fill=INK, width=S)


def port(box, side):
    return {'l': (box.x, box.cy), 'r': (box.x + box.w, box.cy),
            't': (box.cx, box.y), 'b': (box.cx, box.y + box.h)}[side]


def connect(d, src, dst, kind='assoc', label=None, mid=None, side=None, src_label=None, dst_label=None, ports=None):
    """Elbow connector from src to dst.

    side 'v' leaves/enters through top or bottom, 'h' through left or right;
    ports=(src_side, dst_side) with sides from 'lrtb' overrides both.
    """
    if ports is None:
        if side is None:
            side = 'v' if abs(dst.cy - src.cy) > abs(dst.cx - src.cx) * 0.6 else 'h'
        if side == 'v':
            ports = ('b', 't') if dst.cy > src.cy else ('t', 'b')
        else:
            ports = ('r', 'l') if dst.cx > src.cx else ('l', 'r')
    a, b = port(src, ports[0]), port(dst, ports[1])
    if ports[0] in 'tb':
        my = mid * S if mid is not None else (a[1] + b[1]) // 2
        pts = [a, (a[0], my), (b[0], my), b]
    else:
        mx = mid * S if mid is not None else (a[0] + b[0]) // 2
        pts = [a, (mx, a[1]), (mx, b[1]), b]
    end = arrowhead(d, pts[-1], pts[-2] if pts[-2] != pts[-1] else pts[-3], kind)
    pts[-1] = end
    for p, q in zip(pts, pts[1:]):
        if kind in ('realize', 'depend'):
            dashed(d, p, q)
        else:
            d.line([p, q], fill=INK, width=S)
    small = f(FONT_I, 10)
    if label:
        lx, ly = (pts[1][0] + pts[2][0]) / 2, (pts[1][1] + pts[2][1]) / 2
        w = small.getlength(label)
        d.rectangle([lx - w / 2 - 2 * S, ly - 7 * S, lx + w / 2 + 2 * S, ly + 7 * S], fill=(255, 255, 255))
        d.text((lx - w / 2, ly - 6 * S), label, font=small, fill=INK)
    for text, (x, y), side_ in ((src_label, a, ports[0]), (dst_label, b, ports[1])):
        if not text:
            continue
        w = small.getlength(text)
        offset = {'t': (4 * S, -16 * S), 'b': (4 * S, 3 * S), 'l': (-w - 4 * S, -16 * S), 'r': (4 * S, -16 * S)}[side_]
        d.text((x + offset[0], y + offset[1]), text, font=small, fill=INK)


def row(boxes, x, gap=16):
    """Places boxes left to right starting at x (canvas units) with a fixed gap; returns the end x."""
    for b in boxes:
        b.x = x * S
        x += b.w / S + gap
    return x


def note(d, x, y, lines, w=None):
    fn = f(FONT, 11)
    w = w or max(fn.getlength(l) for l in lines) / S + 16
    h = 8 + 15 * len(lines)
    X, Y, W, H = x * S, y * S, w * S, h * S
    d.polygon([(X, Y), (X + W - 10 * S, Y), (X + W, Y + 10 * S), (X + W, Y + H), (X, Y + H)], fill=NOTE, outline=INK)
    for i, l in enumerate(lines):
        d.text((X + 8 * S, Y + (5 + 15 * i) * S), l, font=fn, fill=INK)


def canvas(w, h, title):
    img = Image.new('RGB', (w * S, h * S), (255, 255, 255))
    d = ImageDraw.Draw(img)
    d.text((14 * S, 10 * S), title, font=f(FONT_B, 16), fill=INK)
    return img, d


def save(img, name):
    OUT.mkdir(parents=True, exist_ok=True)
    img = img.resize((img.width // S * 3 // 2, img.height // S * 3 // 2), Image.LANCZOS)
    img.save(OUT / name)
    print('wrote', OUT / name, img.size)


# ---------------------------------------------------------------- 1. AST
def ast_diagram():
    img, d = canvas(1500, 700, 'Mimir policy language: abstract syntax tree (package mimir.dsl)')
    policy = Box('Policy', 40, 60, ['-rules: List<Rule>'], ['+rules(): List<Rule>', '+rule(name): Rule', '+size(): int'])
    rule = Box('Rule', 40, 240, ['-name: String', '-priority: int  {1..10}', '-line: int'],
               ['+condition(): Condition', '+actions(): List<Action>'])
    c_kids = [Box('Compare', 0, 220, ['op', 'left, right: Expr']), Box('Between', 0, 220, ['value, low,', 'high: Expr']),
              Box('CategoryIs', 0, 220, ['variable, label']), Box('And', 0, 220, ['parts: List']),
              Box('Or', 0, 220, ['parts: List']), Box('Not', 0, 220, ['operand'])]
    end = row(c_kids, 360)
    e_kids = [Box('Quantity', 0, 220, ['value, unit: Unit']), Box('Variable', 0, 220, ['name, line, column']),
              Box('Binary', 0, 220, ['op, left, right']), Box('Negate', 0, 220, ['operand'])]
    row(e_kids, end + 40)
    cond = Box('Condition', 0, 60, [], ['+accept(Visitor<R>): R'], abstract=True)
    cond.x = (c_kids[0].x + c_kids[-1].x + c_kids[-1].w) // 2 - cond.w // 2
    expr = Box('Expr', 0, 60, [], ['+accept(Visitor<R>): R'], abstract=True)
    expr.x = (e_kids[0].x + e_kids[-1].x + e_kids[-1].w) // 2 - expr.w // 2
    a_kids = [Box('IrrigateTo', 0, 600, ['target: Variable']), Box('IrrigateAmount', 0, 600, ['amount: Expr']),
              Box('Skip', 0, 600, [], [], stereo='singleton'), Box('Fallback', 0, 600, [], [], stereo='singleton'),
              Box('Alert', 0, 600, ['message'])]
    row(a_kids, 360, gap=24)
    action = Box('Action', 0, 440, [], ['+accept(Visitor<R>): R'], abstract=True)
    action.x = (a_kids[0].x + a_kids[-1].x + a_kids[-1].w) // 2 - action.w // 2
    unit = Box('Unit', 0, 440, ['MM  PERCENT  HOURS  NONE'], stereo='enumeration')
    unit.x = e_kids[0].x
    boxes = [policy, rule, cond, expr, action, unit] + c_kids + e_kids + a_kids
    for b in boxes:
        b.draw(d)
    for k in c_kids:
        connect(d, k, cond, 'inherit', side='v', mid=180)
    for k in e_kids:
        connect(d, k, expr, 'inherit', side='v', mid=180)
    for k in a_kids:
        connect(d, k, action, 'inherit', side='v', mid=560)
    connect(d, rule, policy, 'compose', side='v', src_label='0..*', dst_label='1')
    connect(d, rule, cond, 'assoc', label='condition', side='h', mid=330)
    connect(d, rule, action, 'assoc', label='actions 1..*', side='h', mid=330)
    connect(d, e_kids[0], unit, 'assoc', side='v', mid=400)
    note(d, 1230, 440, ['Every node is immutable.', 'Lists are copied in, returned unmodifiable.',
                        'Each hierarchy has its own Visitor<R>', 'interface (Visitor pattern).'])
    save(img, '1-ast-class-diagram.png')


# ---------------------------------------------------------------- 2. language pipeline
def pipeline_diagram():
    img, d = canvas(1240, 560, 'Mimir policy language: parsing, checking and evaluation')
    loader = Box('PolicyLoader', 40, 60, [], ['+load(source): LoadResult', '+loadFile(path): LoadResult',
                                              '-split(tokens): List<List<Token>>', '-parseChunk(chunk): Rule'], stereo='utility')
    result = Box('LoadResult', 470, 60, [], ['+policy(): Policy', '+diagnostics(): List', '+hasErrors(): boolean'])
    diag = Box('Diagnostic', 720, 60, ['kind: SYNTAX | SEMANTIC', 'line, column, message'])
    lexer = Box('MimirLexer', 40, 260, [], [], stereo='ANTLR generated')
    parser = Box('MimirParser', 200, 260, [], ['+singleRule()'], stereo='ANTLR generated')
    builder = Box('AstBuilder', 470, 260, ['-sink: List<Diagnostic>'], ['+build(Rule_Context): Rule'])
    checker = Box('SemanticChecker', 720, 260, [], ['+check(Rule): List<Diagnostic>'], stereo='utility')
    base = Box('MimirBaseVisitor<Object>', 440, 420, [], [], stereo='ANTLR generated')
    catalog = Box('VariableCatalog', 740, 420, [], ['+lookup(name): Info', '+all(): Map'], stereo='utility')
    evaluator = Box('Evaluator', 990, 60, [], ['+evaluate(Policy, EvalContext)', '    : List<Firing>'], stereo='utility')
    ctx = Box('EvalContext', 990, 190, [], ['+number(name): double', '+category(name): String'])
    firing = Box('Firing', 990, 310, ['ruleName, priority'], ['+directives(): List'])
    directive = Box('Directive', 990, 430, ['kind: IRRIGATE|SKIP|FALLBACK|ALERT', 'amountMm, message'])
    boxes = [loader, lexer, parser, base, builder, checker, catalog, result, diag, evaluator, ctx, firing, directive]
    for b in boxes:
        b.draw(d)
    connect(d, loader, lexer, 'depend', side='v', mid=225, label='lex once')
    connect(d, loader, parser, 'depend', side='v', mid=225, label='parse each rule')
    connect(d, lexer, parser, 'depend', side='h', label='tokens')
    connect(d, parser, builder, 'depend', side='h', label='parse tree')
    connect(d, builder, checker, 'depend', side='h', label='Rule')
    connect(d, builder, base, 'inherit', side='v')
    connect(d, checker, catalog, 'depend', side='v')
    connect(d, loader, result, 'depend', side='h', label='returns')
    connect(d, result, diag, 'assoc', side='h', dst_label='0..*')
    connect(d, evaluator, ctx, 'depend', side='v', label='reads')
    connect(d, ctx, firing, 'depend', side='v', label='produces')
    connect(d, directive, firing, 'compose', side='v', src_label='1..*')
    note(d, 40, 400, ['Error recovery: tokens are split at each RULE', 'keyword and every rule is parsed alone, so a',
                      'broken rule is reported and skipped while', 'the others still load.'])
    save(img, '2-language-pipeline.png')


# ---------------------------------------------------------------- 3. domain and control
def control_diagram():
    img, d = canvas(1240, 700, 'Mimir controller: domain model, proposers and decision engine')
    zone = Box('ZoneState', 40, 60, ['-history: Deque<TelemetryRecord>', '-storageMm, lastTheta: double',
                                     '-hoursSinceIrrigation: int', '-etSinceLastMm: double'],
               ['+observe(TelemetryRecord)', '+recordIrrigation(mm)', '+history(): List', '+lastHours(n): List',
                '-checkRep(): boolean'], stereo='ADT, mutable')
    rec = Box('TelemetryRecord', 40, 330, ['zoneId, hour, theta', 'rainMm, etMm, stage'], ['+thetaValid(): boolean'], stereo='immutable')
    soil = Box('SoilProfile', 280, 330, ['fcTheta, wpTheta, zRootMm'], ['+fcMm()  +wpMm()', '+levelAtDepletion(f)'], stereo='immutable')
    stage = Box('CropStage', 280, 470, ['INITIAL DEVELOPMENT', 'FLOWERING LATE'], ['+forDay(day, season)'], stereo='enumeration')
    log = Box('EventLog', 40, 470, ['zoneId, day, storageMm, imaxMm', 'firedRules, anchorsMm: List', 'chosenMm, grantedMm, alerts'],
              [], stereo='immutable')
    inp = Box('DecisionInput', 380, 60, ['storageMm, imaxMm', 'forecast: List<Forcing>', 'context: EvalContext'],
              ['+from(ZoneState, day, cfg)'], stereo='immutable')
    proposer = Box('Proposer', 660, 60, [], ['+propose(DecisionInput): Proposal'], stereo='interface')
    dslp = Box('DslProposer', 560, 220, ['-policy: Policy'], [])
    web = Box('WebhookProposer', 760, 220, ['-transport: Transport', '-dsl: DslProposer'], ['+fromEnvironment(dsl)'])
    transport = Box('Transport', 1000, 220, [], ['+post(json): String'], stereo='interface')
    http = Box('HttpTransport', 1010, 340, ['url, token, timeoutMs'], [])
    proposal = Box('Proposal', 960, 60, ['source, anchorsMm', 'firedRules, alerts, fallback'], [], stereo='immutable')
    engine = Box('DecisionEngine', 560, 400, ['-proposer: Proposer', '-cfg: MimirConfig'],
                 ['+decide(DecisionInput): Decision', '+revise(a, in, rounds, trace)', '-candidates(anchors, imax)'])
    decision = Box('Decision', 900, 470, ['chosenMm, candidateCount', 'revisionTraces'], [], stereo='immutable')
    rollout = Box('Rollout', 560, 590, [], ['+simulate(S, I, horizon, soil, cfg)'], stereo='utility')
    result = Box('RolloutResult', 900, 590, ['violations(), cost()'], [], stereo='immutable')
    wb = Box('WaterBalance', 280, 600, [], ['+next  +drainage  +iMax  +gate'], stereo='utility')
    boxes = [zone, rec, soil, stage, log, inp, proposer, dslp, web, transport, http, proposal, engine, decision, rollout, result, wb]
    for b in boxes:
        b.draw(d)
    connect(d, rec, zone, 'compose', side='v', src_label='0..168')
    connect(d, zone, soil, 'assoc', side='h')
    connect(d, rec, stage, 'assoc', side='h', mid=262)
    connect(d, inp, zone, 'depend', side='h', label='from')
    connect(d, dslp, proposer, 'realize', side='v', mid=180)
    connect(d, web, proposer, 'realize', side='v', mid=180)
    connect(d, web, dslp, 'assoc', side='h', label='fallback')
    connect(d, web, transport, 'assoc', side='h')
    connect(d, http, transport, 'realize', side='v')
    connect(d, proposer, proposal, 'depend', side='h', label='returns')
    connect(d, engine, dslp, 'assoc', side='v', label='proposer: Proposer')
    connect(d, engine, decision, 'depend', side='h', label='creates')
    connect(d, engine, rollout, 'depend', side='v')
    connect(d, rollout, result, 'depend', side='h')
    connect(d, rollout, wb, 'depend', side='h')
    note(d, 900, 400, ['Postcondition of decide():', '0 <= chosenMm <= imax, whatever', 'the proposer suggested.'])
    save(img, '3-controller-class-diagram.png')


# ---------------------------------------------------------------- 4. concurrency
def concurrency_diagram():
    img, d = canvas(1080, 470, 'Mimir concurrency: one worker thread per zone (package mimir.sim)')
    farm = Box('FarmSimulation', 40, 60, [], ['+run(Proposer, Settings, cfg): FarmReport'], stereo='utility')
    pool = Box('ExecutorService', 40, 200, ['fixed pool, one thread per zone'], [], stereo='java.util.concurrent')
    worker = Box('ZoneAgentWorker', 380, 200, ['-zone: ZoneState', '-field: FieldSimulator', '-weather: WeatherGenerator'],
                 ['+call(): ZoneReport'], stereo='Callable<ZoneReport>')
    budget = Box('WaterBudget', 760, 60, ['-lock: ReentrantLock', '-usedMm: double', '-ledger: Map<String,Double>'],
                 ['+reserve(zone, mm): double', '+usedMm()  +grantedTo(zone)'], stereo='shared, thread-safe')
    journal = Box('EventJournal', 760, 260, ['-queue: BlockingQueue<EventLog>', '-thread: Thread'],
                  ['+submit(EventLog)', '+close(): List<EventLog>'], stereo='message passing')
    engine = Box('DecisionEngine', 400, 60, [], ['+decide(DecisionInput)'], stereo='shared, immutable')
    field = Box('FieldSimulator', 380, 380, ['true storage, faults'], ['+step(hour, forcing, stage)'], stereo='confined')
    report = Box('FarmReport', 40, 380, ['zones: List<ZoneReport>', 'events: List<EventLog>'], [], stereo='immutable')
    boxes = [farm, pool, worker, budget, journal, engine, field, report]
    for b in boxes:
        b.draw(d)
    connect(d, farm, pool, 'depend', side='v', label='invokeAll')
    connect(d, pool, worker, 'assoc', side='h', label='runs N', dst_label='N')
    connect(d, worker, engine, 'assoc', side='v', label='shared')
    connect(d, worker, budget, 'assoc', side='h', label='reserve()')
    connect(d, worker, journal, 'assoc', side='h', label='submit()', mid=700)
    connect(d, field, worker, 'compose', side='v')
    connect(d, farm, report, 'depend', ports=('l', 'l'), mid=22, label='returns')
    note(d, 760, 400, ['Shared: engine (immutable), budget (lock),', 'journal (BlockingQueue).',
                       'Confined to one thread: ZoneState,', 'FieldSimulator, WeatherGenerator.'])
    save(img, '4-concurrency-class-diagram.png')


# ---------------------------------------------------------------- 5. sequence
def sequence_diagram():
    names = ['ZoneAgentWorker', 'FieldSimulator', 'ZoneState', 'DecisionEngine', 'DslProposer', 'Rollout', 'WaterBudget', 'EventJournal']
    W, H = 1220, 900
    img, d = canvas(W, H, 'Sequence: one zone-day (paper Sec. 3: propose, verify/revise, select, gate)')
    fb, fn, fi = f(FONT_B, 12), f(FONT, 11), f(FONT_I, 11)
    xs = [90 + i * 150 for i in range(len(names))]
    top, bottom = 50, 880
    for x, n in zip(xs, names):
        w = fb.getlength(n) / S + 16
        d.rectangle([(x - w / 2) * S, top * S, (x + w / 2) * S, (top + 26) * S], fill=HEAD, outline=INK, width=S)
        d.text(((x - w / 2 + 8) * S, (top + 6) * S), n, font=fb, fill=INK)
        dashed(d, (x * S, (top + 26) * S), (x * S, bottom * S), dash=5)

    y = [100]

    def msg(i, j, text, ret=False, dy=34):
        a, b = xs[i] * S, xs[j] * S
        yy = y[0] * S
        if i == j:
            d.line([(a, yy), (a + 40 * S, yy), (a + 40 * S, yy + 18 * S), (a + 2 * S, yy + 18 * S)], fill=INK, width=S)
            arrowhead(d, (a + 2 * S, yy + 18 * S), (a + 40 * S, yy + 18 * S), 'assoc')
            d.text((a + 46 * S, yy - 2 * S), text, font=fi, fill=INK)
            y[0] += dy + 10
            return
        (dashed if ret else (lambda dd, p, q: dd.line([p, q], fill=INK, width=S)))(d, (a, yy), (b, yy))
        arrowhead(d, (b, yy), (a, yy), 'assoc')
        tx = min(a, b) + 6 * S
        d.text((tx, yy - 16 * S), text, font=fi if ret else fn, fill=INK)
        y[0] += dy

    def frame(label, y0, y1, x0=40, x1=1190):
        d.rectangle([x0 * S, y0 * S, x1 * S, y1 * S], outline=INK, width=S)
        w = fb.getlength(label) / S + 12
        d.polygon([(x0 * S, y0 * S), ((x0 + w) * S, y0 * S), ((x0 + w) * S, (y0 + 12) * S),
                   ((x0 + w - 8) * S, (y0 + 20) * S), (x0 * S, (y0 + 20) * S)], fill=(255, 255, 255), outline=INK)
        d.text(((x0 + 5) * S, (y0 + 3) * S), label, font=fb, fill=INK)

    y0 = y[0] - 8
    y[0] += 30
    msg(0, 1, 'step(hour, forcing, stage)')
    msg(1, 0, 'TelemetryRecord', ret=True)
    msg(0, 2, 'observe(record)   [assert checkRep()]')
    frame('loop [24 hours]', y0, y[0] - 14)
    y[0] += 10
    msg(0, 2, 'DecisionInput.from(zone, day, cfg)')
    msg(2, 0, 'input: storage, imax, persistence forecast, EvalContext', ret=True)
    msg(0, 3, 'decide(input)')
    msg(3, 4, 'propose(input)')
    msg(4, 4, 'Evaluator.evaluate(policy, ctx): fired rules, tiers')
    msg(4, 3, 'Proposal(anchors, alerts, fallback)', ret=True)
    y1 = y[0] - 8
    y[0] += 14
    msg(3, 3, 'revise(anchor, in, roundsLeft - 1, trace)   [recursion, depth <= 3]')
    msg(3, 5, 'simulate(S, anchor, forecast)')
    msg(5, 3, 'drainage? wilting? -> accept or revise', ret=True)
    frame('loop [each anchor]', y1, y[0] - 14)
    y2 = y[0] - 4
    y[0] += 18
    msg(3, 5, 'simulate(S, candidate, forecast)')
    msg(5, 3, 'RolloutResult(violations, cost)', ret=True)
    frame('loop [each candidate: 0, imax, anchor +- 5 mm]', y2, y[0] - 12)
    y[0] += 8
    msg(3, 3, 'select min (violations, cost, mm); gate to [0, imax]')
    msg(3, 0, 'Decision(chosenMm)', ret=True)
    msg(0, 6, 'reserve(zoneId, chosenMm)   [ReentrantLock]')
    msg(6, 0, 'granted <= chosen', ret=True)
    msg(0, 1, 'irrigate(granted)')
    msg(0, 7, 'submit(EventLog)   [BlockingQueue]')
    save(img, '5-sequence-zone-day.png')


if __name__ == '__main__':
    ast_diagram()
    pipeline_diagram()
    control_diagram()
    concurrency_diagram()
    sequence_diagram()

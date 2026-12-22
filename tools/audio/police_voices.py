#!/usr/bin/env python3
"""The voices of the police job, spoken once here by an open model and shipped as recordings (assets/jobs/voices.ogg + voices.txt):
the control room's four dispatchers, the other patrols, you, the colleague, the helicopter, the loudhailers and the people stopped.
Model: Supertonic 3 (Supertone Inc., code MIT, weights OpenRAIL-M), run with sherpa-onnx. The lines are read out of the game's own
sources, so a line changed there is spoken anew here. The game puts a sentence together from the longest pieces it finds.
usage: police_voices.py MODELDIR OUTDIR [list | make | check | pack]      needs: pip install sherpa-onnx soundfile scipy faster-whisper, ffmpeg"""
import sys, os, re, json, hashlib, subprocess, unicodedata
import numpy as np
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..')); K = ROOT + '/app/src/main/java/com/blazebaal/venice/'; A = ROOT + '/app/src/main/assets/'
MODEL, OUT, CMD = sys.argv[1], sys.argv[2], (sys.argv[3] if len(sys.argv) > 3 else 'list')
# group: speaker of the model, pitch against his own, pace, what it sounds through
G = {'d0': (1, 1.0, 1.14, 'radio'), 'd1': (3, 1.0, 1.10, 'radio'), 'd2': (6, 1.0, 1.14, 'radio'), 'd3': (9, 1.0, 1.10, 'radio'),
     'p0': (5, .95, 1.18, 'radio'), 'p1': (8, 1.06, 1.18, 'radio'), 'p2': (2, .97, 1.18, 'radio'), 'p3': (7, .92, 1.16, 'radio'),
     'yr': (5, 1.0, 1.16, 'radio'), 'you': (5, 1.0, 1.06, 'dry'), 'yh': (5, 1.0, .98, 'horn'), 'mate': (8, 1.0, 1.14, 'dry'), 'hr': (7, 1.0, 1.14, 'rotor'), 'hh': (7, 1.0, .96, 'horn'),
     'm0': (8, .92, 1.08, 'dry'), 'm1': (6, 1.05, 1.14, 'dry'), 'f0': (0, 1.0, 1.10, 'dry'), 'f1': (4, .97, 1.10, 'dry'), 'kid': (4, 1.24, 1.05, 'dry')}
ROOM = ['d0', 'd1', 'd2', 'd3']; PATROL = ['p0', 'p1', 'p2', 'p3']; FOLK = ['m0', 'm1', 'f0', 'f1']
NAMES = {'d0': 'Marta', 'd1': 'Giulia', 'd2': 'Sandro', 'd3': 'Nicola'}
def src(p): return open(K + p, encoding='utf8').read()
def strings(t): return [s.replace('\\n', ' ') for s in re.findall(r'"((?:[^"\\]|\\.)*)"', t)]
def key(t):
    """how a text is looked up: small letters, no accents or marks (jobs/PoliceVoice.key does the same)"""
    t = unicodedata.normalize('NFD', t.lower()); t = ''.join(c for c in t if unicodedata.category(c) != 'Mn'); return ' '.join(re.sub(r"[^a-z0-9]+", ' ', t).split())
def place(n):
    n = re.sub(r'\(.*?\)', '', n); n = re.split(r' - | · ', n)[0]; n = re.sub(r'^F\.te\b', 'Fondamente', n); n = re.sub(r"\b(Scomenzera|Santa Chiara|Sant'Andrea|Parisi)\b.*", '', n) if n.startswith('Piazzale') else n
    return re.sub(r'\s+(SX|DX|[A-H]\d?)\s*$', '', n.strip()).strip()
TO = {'Ferrovia': 'alla', 'Giudecca': 'alla', 'Ospedale': "all'", 'Cimitero': 'al', 'Cimitero di San Michele': 'al', 'Lido': 'al', 'Arsenale': "all'", 'Redentore': 'al', 'Salute': 'alla', 'Tronchetto': 'al', 'Tronchetto Mercato': 'al', 'Zattere': 'alle', 'Giardini': 'ai',
      'Giardini della Biennale': 'ai', 'Guglie': 'alle', 'Tre Archi': 'ai', 'Accademia': "all'", 'Punta della Dogana': 'alla', 'Canal Grande': 'in', 'Canale Della Giudecca': 'nel', 'Bacini': 'ai', 'Bacino Di San Marco': 'in', 'Laguna di Venezia': 'in', 'Palanca': 'alla', 'Celestia': 'alla',
      'Zitelle': 'alle', 'Orto': "all'", 'Fondamente Nove': 'alle', 'Piazza San Marco': 'in', 'Ponte di Rialto': 'al', "Ponte dell'Accademia": 'al', 'Ponte della Costituzione': 'al', 'Sacca Fisola': 'a'}
def to(p): a = TO.get(p, 'a'); return a + ('' if a.endswith("'") else ' ') + p
def joined(t):
    """a + il = al, da + l' = dall' ... (core/PatrolCheck.joined does the same)"""
    f = lambda m: {'a': {'il': 'al', 'la': 'alla', 'le': 'alle', "l'": "all'"}, 'da': {'il': 'dal', 'la': 'dalla', 'le': 'dalle', "l'": "dall'"}}[m[1].lower()][m[2]]
    return re.sub(r"\b(a|A|da|Da) (il|la|le|l')(?=[ A-Z])", lambda m: (f(m).capitalize() if m[1][0].isupper() else f(m)), t)
L = {}   # group -> key -> (words, language)
def add(gs, text, lang='it', k=None):
    text = text.strip(' ,;:'); kk = k or key(text)
    if kk and text:
        for g in ([gs] if isinstance(gs, str) else gs): L.setdefault(g, {}).setdefault(kk, (text, lang))
def pieces(gs, t, lang='it'):
    """a line with holes in it: what stands between the holes"""
    for s in re.split(r'\$\{(?:[^{}]|\{[^}]*\})*\}|\$\w+|%s|\{[a-z]\}', t):
        s = re.sub(r"^\W+|[\s,;:]+$", '', s); s = re.sub(r"\s+(a|di|da|in zona|zona|verso|vicino a|davanti a)$", lambda m: {'vicino a': ' vicino', 'davanti a': ' davanti'}.get(m[1], ''), s)
        if len(key(s)) > 2: add(gs, s, lang)
def build():
    # ---- the places, as the end of whatever was being said
    P = sorted({place(' '.join(l.split()[5:])) for l in open(A + 'taxi_points.txt', encoding='utf8') if not l.startswith('#')} - {''})
    for p in P:
        q = {"Ca' D'oro": "Ca' d'Oro"}.get(p, p)
        for g in ROOM + PATROL + ['yr', 'mate', 'hr']: add(g, f'{to(q)}.', k='a ' + key(q))
        for g in ROOM + ['hr']: add(g, f'zona {q}.', k='zona ' + key(q))
        for g in PATROL + ['yr']: add(g, f'{q}.', k=key(q))
    # ---- the control room and the patrols
    r = src('core/PatrolRadio.kt'); enum = r[r.index('enum class Kind'):r.index('enum class State')]
    for m in re.finditer(r'listOf\((.*?)\), listOf\((.*?)\)\)', enum):
        for s in strings(m[1]): pieces(ROOM, s)
        for s in strings(m[2]): pieces(PATROL, s)
    for s in ('Centrale a pattuglia uno.', 'Centrale a tutte le pattuglie.', 'Siete i più vicini, potete andare?', 'Pattuglia uno, mi ricevete?', 'Serve qualcuno'): add(ROOM, s)
    for i, w in enumerate(('due', 'tre', 'quattro', 'cinque', 'sei', 'sette')): add(PATROL[i % 4], f'Pattuglia {w}.', k='pattuglia ' + w)
    for s in ('Ricevuto, andiamo noi.', 'Siamo in zona, ci pensiamo noi.', 'Arriviamo in pochi minuti.', 'Siamo sul posto.', 'Ricevuto, arriviamo a darvi una mano!', 'Siamo dietro di voi, lo chiudiamo.', 'Gli tagliamo la strada noi.', 'Ce l\'abbiamo davanti, non passa.', 'Colpi d\'arma da fuoco! State bassi!', 'Lo teniamo da questo lato.', 'È fermo. È circondato.', 'Tutto sotto controllo, bel lavoro.'): add(PATROL, s)
    for s in ('Pattuglia uno, ricevuto. Andiamo noi.', 'Centrale, siamo impegnati. Passo.', 'Centrale', 'Tutto risolto.', "Non c'è più nessuno.", "Centrale, non riusciamo. Mandate un'altra pattuglia.", 'Centrale, un controllo sulla persona.', 'Centrale, controllo targa.', 'Centrale, chiediamo rinforzi!', "Centrale, serve un'idroambulanza alla nostra posizione!",
              'Centrale, ci sparano! Ripeto, ci sparano addosso!', 'Centrale, mandate l\'elicottero, subito!', 'Il motore è andato, sono fermi. Chiudeteli!', 'Si sono arresi. Armi in acqua, tutti fermi.'): add('yr', s)
    # ---- what they say by themselves, each in their own way: so that you come to know them
    who = {'d0': ('Buonasera pattuglia uno, qui Marta. Stasera ci sono io.', 'Ciao pattuglia uno, sono ancora Marta. Bentornati.', 'Bel lavoro ragazzi. Il caffè lo offro io.', 'Oggi va così. Vi voglio interi, mi raccomando.', 'Fine turno. Buon riposo, ci sentiamo presto.'),
           'd1': ('Pattuglia uno, centrale operativa. Qui Giulia, vi seguo io.', 'Pattuglia uno, di nuovo Giulia. Si ricomincia.', 'Ottimo. Lo metto subito a rapporto.', 'Ricevuto. Capita, passiamo oltre.', 'Turno chiuso. Grazie, è stato un bel lavoro.'),
           'd2': ('Uno, qui Sandro dalla centrale. Pronti?', 'Eccovi! Sandro in centrale. Come l\'altra volta, ma meglio.', 'Grandissimi! Questa la racconto a tutti.', 'Eh vabbè. La prossima li prendiamo.', 'Io stacco, staccate anche voi. Buonanotte!'),
           'd3': ('Pattuglia uno, centrale. Sono Nicola. Occhi aperti, stasera.', 'Nicola in centrale. Bentornati, uno.', 'Ricevuto. Ben fatto, davvero.', 'Copiato. Meglio così che farsi male.', 'Fine servizio. State attenti a rientrare.')}
    for g, v in who.items():
        for i, s in enumerate(v): add(g, s, k=f'x {("first", "again", "good", "bad", "end")[i]}')
    for s in ('Centrale a pattuglia uno, intervento speciale.', "Ricevuto, l'idroambulanza vi aspetta", 'Colpi d\'arma da fuoco segnalati! A tutte le pattuglie, convergere subito!', 'Rinforzi in arrivo, tenete duro.', "L'elicottero è decollato. Falco uno è da voi fra poco.", "L'elicottero non può alzarsi con questo tempo.", 'Falco uno rientra alla base.', 'Attenzione, sono armati. Non avvicinatevi troppo.',
              'La targa risulta rubata tre giorni fa.', 'Nessuna denuncia, è tutto regolare.', 'L\'assicurazione risulta scaduta.', 'Attenzione, è ricercato. Procedete con cautela.', 'Il numero non risulta. Documento non valido.', 'Nessun precedente, ma la patente nautica è scaduta.', 'Nessun precedente. Non risulta nessuna patente nautica.', 'Nessun precedente, tutto in regola.'): add(ROOM, s)
    for k, s in (('risulta rubata tre giorni fa', 'La targa risulta rubata tre giorni fa.'), ('nessuna denuncia', 'Nessuna denuncia, è tutto regolare.'), ('assicurazione scaduta', "L'assicurazione risulta scaduta."), ('e ricercato procedete con cautela', 'Attenzione, è ricercato. Procedete con cautela.'), ('non risulta documento non valido', 'Il numero non risulta. Documento non valido.'), ('pattuglia uno attenzione', 'Pattuglia uno, attenzione.')): add(ROOM, s, k=k)
    m = src('core/PoliceMission.kt')
    for c in re.findall(r'enum class Kind.*?\n    }', m, re.S)[:1]:
        for s in strings(c):
            if len(s) > 26: pieces(ROOM, s)
    rest = m[m.index('class Say('):]
    for w, body in re.findall(r'Say\((PatrolRadio\.ROOM|"[A-Z][^"]*"|if \(kind[^)]*\)[^,]*),(.*)', rest):
        body = body.split('ev.add(Ev.Info')[0]; g = ROOM if 'ROOM' in w else {'"Collega"': 'mate', '"Tu"': 'yh'}.get(w, FOLK)
        for s in strings(body):
            if len(s) > 9 and not re.match(r'[A-Z ]+$', s): pieces(g, s, 'en' if s.startswith('Thank') else 'it')
    for a in re.findall(r'(?:private )?val [A-Z]+ *= *listOf\((.*?)\)\n', m, re.S):
        for s in strings(a):
            if len(s) > 7: pieces(FOLK, s)
    for n in range(2, 13): add(ROOM, f'Un testimone conta {n} persone in acqua.')
    # ---- the colleague
    run = src('jobs/PoliceRun.kt')
    for b in re.findall(r'mate\((.*)', run):
        for s in strings(b.split('Events.')[0]):
            if len(s) > 9 and '$' not in s: add('mate', s)
    add('mate', 'Va troppo forte. Lo fermiamo?', k='lo fermiamo'); add('mate', 'Ha buttato qualcosa in acqua! Sta affondando piano.')
    for t in re.findall(r'[A-Z]+\("([^"]+)", "\w+"\)', src('core/PoliceCalls.kt')[:4000]): add('mate', f'Occhi aperti: {t.lower()}.')
    for s in ('Sparano! Giù la testa!', 'Hanno una pistola! Sta\' basso!', 'Mira al motore, non a loro!', 'Preso! Continua così!', 'Il motore fuma, un altro colpo!', 'Ricarica, ti copro io!', 'Eccolo, l\'elicottero! Guarda che faro.', 'Si fermano. È finita.', 'Bel colpo. Davvero.', 'Un colpo ci ha preso la fiancata, teniamo ancora.'): add('mate', s)
    # ---- you: to their face, and over the launch's loudhailer
    chk = src('core/PatrolCheck.kt')
    for s in re.findall(r'you\("((?:[^"\\]|\\.)*)"', chk): pieces('you', s)
    for l in chk.split('\n')[76:86] + chk.split('\n')[163:168]:
        for s in strings(l):
            if len(s) > 14 and '->' not in s: pieces('you', s)
    for n in range(3, 71): add('you', f'{n} chilometri orari oltre il limite.')
    for v in re.findall(r'"([^"]{8,})"', src('core/Pursuit.kt')):
        if v in ('Tranquilli, vi portiamo a riva. Cima a poppa!', 'Documenti della barca e patente, per favore.'): add('you', v)
    for s in ('Ehi, lei! Ho detto accosti!', 'Polizia locale, accosti per favore!', 'Polizia locale! Accosta!', 'Polizia di Venezia! Spegnete i motori, subito!', 'Mani bene in vista! Non muovetevi!', 'Buttate le armi in acqua! Adesso!', 'Siete circondati. È finita.', 'Ultimo avviso! Fermate la barca!', 'Fate largo! Polizia!'): add('yh', s)
    # ---- the helicopter: on the air, and down from the sky
    for s in ('Falco uno in volo, arrivo da voi.', 'Falco uno, vi vedo. Ho il motoscafo sotto il faro.', 'Lo illumino io, voi stategli dietro.', 'Gira a destra, gira a destra!', 'Gira a sinistra, adesso!', 'Va verso la laguna aperta.', "S'infila in un canale stretto, attenti.", 'Persi. Sono sotto un ponte, aspetto dall\'altra parte.', 'Ripresi! Sono di nuovo sotto il faro.', 'Attenzione, vedo un\'arma! Ripeto, sono armati!', 'Il motore fuma, stanno rallentando.', 'Sono fermi. Resto sopra e faccio luce.', 'Poco carburante, fra due minuti rientro.', 'Falco uno rientra. Buon lavoro, ragazzi.', 'Troppo vento qui sopra, mi tengo alto.'): add('hr', s)
    for s in ('Polizia! Fermate la barca!', 'Vi stiamo seguendo dall\'alto. Fermatevi.', 'Spegnete i motori e alzate le mani!', 'Non avete dove andare. Fermatevi subito!', 'Gettate le armi in acqua!', 'Restate fermi dove siete!'): add('hh', s)
    # ---- the people stopped: every line of the book, in four voices, the tourists' in their own language
    for l in open(A + 'jobs/police_lines.txt', encoding='utf8'):
        if l.startswith('#') or '|' not in l: continue
        k, t = l.rstrip('\n').split('|', 1); lang = k[:2] if k[:3] in ('en.', 'fr.', 'de.', 'es.') else 'it'
        if k.startswith('child.') or k.startswith('en.child.') or k.startswith('turn.CHILD'): add('kid', t.replace('{a}', 'o'), lang); continue
        for g in (('m0', 'f0') if lang != 'it' else FOLK):
            u = t.replace('{a}', 'a' if g[0] == 'f' else 'o')
            if '{c}' in u or '{g}' in u:
                for cl in re.split(r'(?<=[.!?,:;])\s+', u):
                    if '{' in cl:
                        if len(re.findall(r'\{[cg]\}', cl)) == 1 and '{n}' not in cl and '{o}' not in cl:
                            for p in WHERE: add(g, joined(cl.replace('{c}', p).replace('{g}', p)) if lang == 'it' else cl.replace('{c}', p).replace('{g}', p), lang)
                        else: pieces(g, cl, lang)
                    else: add(g, cl, lang)
            else: pieces(g, u, lang)
    for f in ('core/Pursuit.kt', 'core/PoliceCalls.kt'):
        for s in strings(src(f)):
            if len(s) > 11 and ' ' in s and re.search(r'[.!?]$', s) and '$' not in s and s[0].isupper() and not L.get('you', {}).get(key(s)) and not L.get('yh', {}).get(key(s)): add(FOLK, s)
    for s in ('Col cavolo!', 'Non mi prendete!', 'Tieniti forte!', 'Spara, spara!', 'State lontani o sparo!', 'Il motore! Ci hanno preso il motore!', 'Va bene, va bene! Ci arrendiamo!', 'Non sparate! Ci fermiamo!', 'Accelera, accelera!', "C'è l'elicottero! Spegni le luci!"): add(('m0', 'm1'), s)
WHERE = [x for x in strings(re.search(r'PLACES = listOf\((.*?)\)\n', src('core/Citizens.kt'))[1])]
build()
ITEMS = [(g, k, t, la) for g in G for k, (t, la) in sorted(L.get(g, {}).items())]
def name(g, t, la): return f'{OUT}/raw/{g}_{hashlib.sha1((repr(G[g]) + t + la).encode()).hexdigest()[:14]}.opus'
if CMD == 'list':
    for g in G: print(g, len(L.get(g, {})), 'pieces', sum(len(t) for t, _ in L.get(g, {}).values()), 'letters')
    print(len(ITEMS), 'in all, about', round(sum(len(t) for _, _, t, _ in ITEMS) / 15 / 60), 'minutes'); sys.exit()

from scipy.signal import butter, sosfilt, sosfiltfilt, resample_poly
from fractions import Fraction
R = np.random.default_rng(5); SR = 44100
def band(x, lo, hi, o=4): return sosfilt(butter(o, [lo, hi], 'band', fs=SR, output='sos'), x)
def peak(x, f, g, q): return x + (10 ** (g / 20) - 1) * sosfilt(butter(1, [f / 2 ** (1 / (2 * q)), f * 2 ** (1 / (2 * q))], 'band', fs=SR, output='sos'), x)
def comp(x, th=.10, ra=5, mk=3.0): e = np.sqrt(np.maximum(sosfiltfilt(butter(1, 12, fs=SR, output='sos'), x * x), 1e-9)); return x * np.minimum(1, (e / th) ** (1 / ra - 1)) * mk
def trim(x): i = np.where(np.abs(x) > .010 * max(.3, np.abs(x).max()))[0]; return x[max(0, i[0] - 900):i[-1] + 2600] if len(i) else x
def through(x, how):
    x = trim(x); x = x / max(1e-6, np.abs(x).max())
    if how == 'dry': x = band(x, 90, 11000, 2); y = np.tanh(comp(x * .6, ra=2.2, mk=1.7) * 1.1)
    elif how == 'horn':
        x = band(x, 420, 5200, 3)
        for f, g, q in ((780, 7, 3), (1650, 8, 3), (2900, 6, 3)): x = peak(x, f, g, q)
        y = np.tanh(comp(x / np.abs(x).max() * .6, ra=7, mk=3.4) * 2.4)
    else:
        x = band(x, 330, 3300); x = peak(x, 1900, 5, 1.2); x = np.tanh(comp(x / np.abs(x).max() * .5) * 2.1) * .55; n = len(x); t = np.arange(n) / SR
        if how == 'rotor': b = band(R.normal(size=n), 340, 1500); x = x + b * (.35 + .65 * np.maximum(0, np.sin(2 * np.pi * 24.6 * t)) ** 3) * .10
        y = band(x + band(R.normal(size=n), 500, 3200) * .012, 300, 3500, 3)
    y = y / np.abs(y).max() * .89; f = 300; y[:f] *= np.linspace(0, 1, f); y[-f * 3:] *= np.linspace(1, 0, f * 3); return y
def make():
    import sherpa_onnx as s
    d = MODEL + '/'; T = s.OfflineTts(s.OfflineTtsConfig(model=s.OfflineTtsModelConfig(supertonic=s.OfflineTtsSupertonicModelConfig(duration_predictor=d + 'duration_predictor.onnx', text_encoder=d + 'text_encoder.onnx', vector_estimator=d + 'vector_estimator.onnx', vocoder=d + 'vocoder.onnx', tts_json=d + 'tts.json', unicode_indexer=d + 'unicode_indexer.bin', voice_style=d + 'voice.bin'), num_threads=2)))
    os.makedirs(OUT + '/raw', exist_ok=True); n = 0
    for g, k, t, la in ITEMS:
        f = name(g, t, la)
        if os.path.exists(f): continue
        v, p, sp, how = G[g]; c = s.GenerationConfig(); c.sid = v; c.num_steps = 10; c.speed = sp / p; c.extra = {'lang': la if la != 'it' or not t.startswith('Thank') else 'en'}
        x = np.array(T.generate(t if t[-1] in '.!?' else t + ',', c).samples, 'f8')
        if p != 1: q = Fraction(p).limit_denominator(60); x = resample_poly(x, q.denominator, q.numerator)
        y = through(x, how); narrow = how in ('radio', 'rotor')
        subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-f', 'f32le', '-ar', str(SR), '-ac', '1', '-i', '-', '-ar', '16000' if narrow else '24000', '-c:a', 'libopus', '-b:a', '13k' if narrow else '19k', '-application', 'voip', f], input=y.astype('f4').tobytes(), check=True)
        n += 1
        if n % 200 == 0: print(n, 'spoken', flush=True)
    print('done', n, flush=True)
def pcm(f, sr=16000): return np.frombuffer(subprocess.run(['ffmpeg', '-loglevel', 'error', '-i', f, '-f', 'f32le', '-ac', '1', '-ar', str(sr), '-'], capture_output=True).stdout, 'f4')
def check():
    """a recogniser listens to every piece (a dozen at a time) and what it can't make out is listed"""
    from faster_whisper import WhisperModel; import difflib
    W = WhisperModel(os.environ['WHISPER'], device='cpu', compute_type='int8', cpu_threads=2); bad = []; gap = np.zeros(11000, 'f4')
    for g in G:
        for la in ('it', 'en', 'fr', 'de', 'es'):
            I = [(k, t) for gg, k, t, l in ITEMS if gg == g and l == la]; i = 0
            while i < len(I):
                buf = []; w = []; n = 0
                while i < len(I) and n < 26 * 16000: x = pcm(name(g, I[i][1], la)); buf += [x, gap]; n += len(x) + len(gap); w.append(I[i]); i += 1
                heard = key(' '.join(s.text for s in W.transcribe(np.concatenate(buf), language=la, beam_size=1, condition_on_previous_text=False)[0])).split(); said = [(a, j) for j, (_, t) in enumerate(w) for a in key(t).split()]
                hit = [0] * len(w); tot = [0] * len(w)
                for _, j in said: tot[j] += 1
                for b in difflib.SequenceMatcher(None, [a for a, _ in said], heard, autojunk=False).get_matching_blocks():
                    for q in range(b.a, b.a + b.size): hit[said[q][1]] += 1
                bad += [(g, la, round(h / max(1, z), 2), t) for (k, t), h, z in zip(w, hit, tot) if h < z * .5]
        print(g, 'heard', len(bad), 'doubtful so far', flush=True)
    json.dump(bad, open(OUT + '/doubtful.json', 'w'), ensure_ascii=False, indent=0)
def pack():
    out = open(A + 'jobs/voices.ogg', 'wb'); idx = []; seen = {}; pos = 0
    for g, k, t, la in ITEMS:
        f = name(g, t, la)
        if f not in seen: b = open(f, 'rb').read(); seen[f] = (pos, len(b)); out.write(b); pos += len(b)
        idx.append(f'{g}|{k}|{seen[f][0]}|{seen[f][1]}')
    out.close(); open(A + 'jobs/voices.txt', 'w', encoding='utf8').write('\n'.join(idx) + '\n'); print(len(idx), 'pieces', round(pos / 1e6, 1), 'MB')
{'make': make, 'check': check, 'pack': pack}[CMD]()

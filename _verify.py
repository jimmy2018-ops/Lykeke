import re, subprocess, os, xml.etree.ElementTree as ET

result=subprocess.run(['git','ls-files','-z'],capture_output=True)
files=[f.decode('utf-8','replace') for f in result.stdout.split(b'\0') if f]
def want(f):
    if f.startswith('scripts/'): return False
    if f=='_verify.py': return False   # 自身不参与内容扫描，避免正则模式自命中
    if f=='项目约定.md': return False   # 规范文件含裁决依据标注，由 PM 管辖，不入轮次扫描
    if f=='界面规范.md': return False   # 测量数据记录含 r261- 迭代编号文件名，属规范文件，由 PM 管辖
    ext=('.java','.xml','.md','.gradle','.kts','.properties','.yml','.yaml','.json','.txt','.pro','.cfg','.gitignore','.gitattributes','.py')
    name=f.rsplit('/',1)[-1]
    return any(name.endswith(e) for e in ext) or f in ('.gitignore','.gitattributes')

# .gitignore / .gitattributes 本职就是写路径规则，豁免路径字样扫描；
# 豁免只针对「路径出现」两条，轮次/竞品等其他闸门照扫。
PATH_RULE_EXEMPT={'.gitignore','.gitattributes'}
# excluded_docs/shot_fw/scripts_fw/scripts_bk 只扫非 docs 文件（docs 内部引用属内容，不属路径泄露）
DOCS_EXEMPT_CHECKS={'excluded_docs','shot_fw','scripts_fw','scripts_bk'}

def basename(f): return f.rsplit('/',1)[-1]

checks=[
    ('scripts_fw',    re.compile(r'scripts/')),
    ('scripts_bk',    re.compile(r'scripts\\')),
    ('round',         re.compile(r'第\s*\d+\s*轮')),
    ('rNNN_',         re.compile(r'\br\d{2,3}_')),
    ('car_dockbar',   re.compile(r'car\.dockbar')),
    ('pkgNever',      re.compile(r'packageNeverMentions')),
    ('R168G',         re.compile(r'R168G')),
    ('excluded_docs', re.compile(r'docs/参考软件版面拆解|docs/应用容器卡片|docs/氛围灯页面')),
    ('shot_fw',       re.compile(r'docs/screenshots/(?!readme)')),
    ('gbtmp_r',       re.compile(r'\.gbtmp/r\d+/')),
    ('r_dash',        re.compile(r'\br\d{2,3}-')),  # 过程轮次文件路径 r69-pbkdf2-...（连字符形式）
]
any_fail=False
for k,p in checks:
    h=[]
    for f in files:
        if not want(f): continue
        if k in ('scripts_fw','scripts_bk','r_dash') and basename(f) in PATH_RULE_EXEMPT: continue
        if k in DOCS_EXEMPT_CHECKS and f.startswith('docs/'): continue
        try: t=open(f,encoding='utf-8').read()
        except: continue
        m=p.search(t)
        if m: h.append((f,m.group()[:70]))
    flag='PASS' if not h else 'FAIL'
    if h: any_fail=True
    print(f'{flag} {k}: {len(h)} hit(s)')
    for f,mg in h[:8]: print(f'  {f}: {mg!r}')

# names_lint：竞品名字面量扫描，来自 compliance/names.txt（gitignored，本地存在时运行）
if os.path.exists('compliance/names.txt'):
    nr=subprocess.run(['git','grep','-l','-i','-F','-f','compliance/names.txt'],capture_output=True)
    n_hits=[l.decode('utf-8','replace').strip() for l in nr.stdout.split(b'\n') if l.strip()]
    n_flag='PASS' if not n_hits else 'FAIL'
    if n_hits: any_fail=True
    print(f'{n_flag} names_lint: {len(n_hits)} file(s)')
    for fh in n_hits[:8]: print(f'  {fh}')
else:
    print('SKIP names_lint: compliance/names.txt not found')

# XML 良构检查：注释/标签被截断时资源合并会直接构建失败，必须静态拦住。
h=[]
for f in files:
    if not f.endswith('.xml'): continue
    if not want(f): continue
    try: ET.parse(f)
    except FileNotFoundError: continue
    except Exception as e: h.append((f,str(e)[:90]))
print(('PASS' if not h else 'FAIL')+f' xml_wellformed: {len(h)} hit(s)')
for f,mg in h[:8]: print(f'  {f}: {mg!r}')
if h: any_fail=True

print()
print('ALL CLEAR' if not any_fail else '--- FAILURES ABOVE ---')

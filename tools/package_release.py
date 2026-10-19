from pathlib import Path
import shutil,zipfile,hashlib,json,re,xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1];dist=root/'dist';dist.mkdir(exist_ok=True)
projects=[root]+[next(path for path in (root.parent/'BountySMP'/name,root.parent/name) if path.is_dir()) for name in ('ConfigurableCrafts','ItemLock')]
versions=[re.search(r'version = "([^"]+)"', (root/'build.gradle.kts').read_text()).group(1),'0.2.3','0.2.0']
jar_names=[]
for project,version in zip(projects,versions):
 jar=project/'build'/'libs'/f'{project.name}-{version}.jar';assert jar.is_file(),jar;shutil.copy2(jar,dist/jar.name);jar_names.append(jar.name)
for name in ['README.md','VERIFICATION.md','CONSISTENCY_REVIEW.md']:shutil.copy2(root/name,dist/name)
totals={}
for project in projects:
 count=failures=skipped=0
 for file in (project/'build'/'test-results'/'test').glob('TEST-*.xml'):
  xml=ET.parse(file).getroot();count+=int(xml.attrib['tests']);failures+=int(xml.attrib['failures'])+int(xml.attrib['errors']);skipped+=int(xml.attrib['skipped'])
 assert failures==0 and skipped==0,(project,failures,skipped)
 totals[project.name]={'tests':count,'failures':failures,'skipped':skipped}
pack_name='MythicItems-ResourcePack-26.2.zip'
manifest={'paper':'26.2.build.129-stable','java':25,'versions':dict(zip([p.name for p in projects],versions)),'tests':totals,'files':{name:hashlib.sha256((dist/name).read_bytes()).hexdigest() for name in jar_names+[pack_name]}}
(dist/'manifest.json').write_text(json.dumps(manifest,indent=2)+'\n')
with zipfile.ZipFile(dist/'MythicItems-release.zip','w',zipfile.ZIP_DEFLATED) as z:
 for name in jar_names+[pack_name,'MythicItems-ResourcePack-26.2.sha1','README.md','VERIFICATION.md','CONSISTENCY_REVIEW.md','manifest.json']:
  z.write(dist/name,name)
 for folder in ['resource-pack','sprites']:
  for p in sorted((root/folder).rglob('*')):
   if p.is_file():z.write(p,p.relative_to(root).as_posix())
with zipfile.ZipFile(dist/'MythicItems-source.zip','w',zipfile.ZIP_DEFLATED) as z:
 for project in projects:
  for p in sorted(project.rglob('*')):
   if not p.is_file():continue
   rel=p.relative_to(project)
   if any(part in {'.git','.gradle','build','dist','test-server','node_modules','client-test','__pycache__'} for part in rel.parts):continue
   if p.name in {'integrations.py','google-java-format.jar','smoke.cjs'}:continue
   z.write(p,((Path(root.name)/rel) if project==root else (Path('BountySMP')/project.name/rel)).as_posix())
print(json.dumps(manifest['tests'],indent=2));print('Release and source archives created.')

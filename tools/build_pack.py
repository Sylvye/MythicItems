"""Package the supplied pixels without resampling or recoloring them."""
from pathlib import Path
from PIL import Image
import json, hashlib, zipfile

root=Path(__file__).resolve().parents[1]
pack=root/'resource-pack'
assets=pack/'assets'/'mythicitems'
sources={key:root/'sprites'/f'{key}.png' for key in ['blazing','dial','totem','guardian','sculk','rend','withered','seraph','nephilim','zephyr']}
def write(path,obj):
 path.parent.mkdir(parents=True,exist_ok=True);path.write_text(json.dumps(obj,indent=2)+'\n',encoding='utf-8',newline='\n')
def model(name):
 write(assets/'models'/'item'/f'{name}.json',{'parent':'minecraft:item/generated','textures':{'layer0':f'mythicitems:item/{name}'}})
def item(name):
 write(assets/'items'/f'{name}.json',{'model':{'type':'minecraft:model','model':f'mythicitems:item/{name}'}})
def texture(name,img):
 path=assets/'textures'/'item'/f'{name}.png';path.parent.mkdir(parents=True,exist_ok=True);img.save(path);model(name)

(root/'sprites').mkdir(exist_ok=True)
for key,source in sources.items():
 target=root/'sprites'/f'{key}.png'
 if not target.exists():raise FileNotFoundError(f'Missing source sprite: {key}')
 img=Image.open(target).convert('RGBA');size=img.height
 assert size==16 and img.width%16==0,(key,img.size)
 frames=[img.crop((i*size,0,(i+1)*size,size)) for i in range(img.width//size)]
 if key in ('blazing','seraph'):
  vertical=Image.new('RGBA',(size,size*len(frames)))
  for i,frame in enumerate(frames):vertical.paste(frame,(0,i*size))
  texture(key,vertical);item(key);write(assets/'textures'/'item'/f'{key}.png.mcmeta',{'animation':{'frametime':2,'interpolate':False}})
 elif key=='dial':
  assert len(frames)==64
  for i,frame in enumerate(frames):texture(f'dial_{i:02}',frame)
  write(assets/'items'/'dial.json',{'model':{'type':'minecraft:range_dispatch','property':'minecraft:time','source':'daytime','wobble':True,'entries':[{'threshold':i/64,'model':{'type':'minecraft:model','model':f'mythicitems:item/dial_{i:02}'}} for i in range(64)],'fallback':{'type':'minecraft:model','model':'mythicitems:item/dial_00'}}})
 elif key=='totem':
  assert len(frames)==4
  # Supplied strip runs from three remaining charges on the left to empty on the right.
  for i,frame in enumerate(frames):texture(f'totem_{3-i}',frame);item(f'totem_{3-i}')
 else:
  assert len(frames)==1
  texture(key,frames[0]);item(key)
 # Verify cropping/transposition preserved every pixel.
 for i,frame in enumerate(frames):
  if key in ('blazing','seraph'):out=Image.open(assets/'textures'/'item'/f'{key}.png').crop((0,i*size,size,(i+1)*size))
  else:out=Image.open(assets/'textures'/'item'/f'{key+"_"+format(i,"02") if key=="dial" else key+"_"+str(3-i) if key=="totem" else key}.png')
  assert frame.tobytes()==out.tobytes()

write(pack/'pack.mcmeta',{'pack':{'min_format':[88,0],'max_format':[88,0],'description':'MythicItems · Unique mythical artifacts'}})

# Validate every custom model and texture reference before releasing the pack.
def check_models(value):
 if isinstance(value,dict):
  if value.get('type')=='minecraft:model':
   assert value['model'].startswith('mythicitems:')
   assert (assets/'models'/(value['model'].split(':',1)[1]+'.json')).is_file(),value
  for child in value.values():check_models(child)
 elif isinstance(value,list):
  for child in value:check_models(child)
for file in (assets/'items').glob('*.json'):check_models(json.loads(file.read_text()))
for file in (assets/'models'/'item').glob('*.json'):
 for reference in json.loads(file.read_text())['textures'].values():
  assert (assets/'textures'/(reference.split(':',1)[1]+'.png')).is_file(),reference
for name in ['guardian','sculk','dial','rend','blazing','withered','seraph','nephilim','zephyr']+[f'totem_{i}' for i in range(4)]:
 assert (assets/'items'/f'{name}.json').is_file(),name
dist=root/'dist';dist.mkdir(exist_ok=True)
archive=dist/'MythicItems-ResourcePack-26.2.zip'
with zipfile.ZipFile(archive,'w',zipfile.ZIP_DEFLATED) as z:
 for path in sorted(pack.rglob('*')):
  if path.is_file():z.write(path,path.relative_to(pack).as_posix())
(dist/'MythicItems-ResourcePack-26.2.sha1').write_text(hashlib.sha1(archive.read_bytes()).hexdigest()+'\n')
print(f'Pack built and pixel-verified: {archive}')

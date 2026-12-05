import json,yaml,re,math,copy
from pathlib import Path
from collections import defaultdict
root=Path('work/cosmetics-shop');out=root/'owned-menus';out.mkdir(exist_ok=True)
catalogue=json.loads((root/'catalogue.json').read_text())
categories={'hats':('Hats & Headwear','LEATHER_HELMET'),'backpacks':('Backpacks','CHEST'),'wings':('Wings','ELYTRA'),'offhand':('Offhand Cosmetics','SHIELD'),'balloons':('Balloons','LEAD'),'armor':('Armor Cosmetics','DIAMOND_CHESTPLATE')}
groups=defaultdict(list)
for file,rows in catalogue.items():
 for cid,d in rows.items():
  name=re.sub(r'<[^>]+>|§[0-9a-fklmnor]','',d['item'].get('name',cid.replace('_',' ').title()),flags=re.I)
  category={'HELMET':'hats','BACKPACK':'backpacks','OFFHAND':'offhand','BALLOON':'balloons','CHESTPLATE':'armor','LEGGINGS':'armor','BOOTS':'armor'}[d['slot']]
  if category=='backpacks' and 'wing' in (cid+' '+name).lower():category='wings'
  groups[category].append((cid,d,name))
def action(slot,name,material,cmds,lore=None):return {'slot':slot,'material':material,'display_name':name,'lore':lore or [],'click_commands':cmds}
def menu(title):
 return {'menu_title':'&8'+title,'size':54,'register_command':False,'update_interval':10,'items':{
  'filler':{'slots':list(range(54)),'material':'BLACK_STAINED_GLASS_PANE','display_name':' ','priority':100},
  'header':action(4,'&b&l'+title,'NETHER_STAR',[],['&7Only cosmetics you own appear here.','&aLeft-click an item to equip it.','&eRight-click an item to remove that slot.']),
  'remove_all':action(48,'&eRemove All Cosmetics','MILK_BUCKET',['[player] hmccosmetics:hmccosmetics unapply all','[refresh]']),
  'shop':action(50,'&bCosmetics Shop','EMERALD',['[close]','[player] shop market/premiums/cosmetics'],['&7Buy more permanent cosmetic unlocks.']),
  'close':action(53,'&cClose','BARRIER',['[close]']),
 }}
files={};hub=menu('My Cosmetics');hub['open_command']=['cosmetic','mycosmetics']
for cat,slot in zip(categories,[20,21,22,23,24,31]):
 name,mat=categories[cat];hub['items'][cat]=action(slot,'&b&l'+name,mat,['[openguimenu] bms_owned_'+cat],['&7Browse your unlocked '+name.lower()+'.'])
files['bms_owned_cosmetics']=hub
slots=[row*9+col for row in range(1,5) for col in range(1,8)]
count=0
for cat,rows in groups.items():
 rows=sorted(rows,key=lambda r:r[2].lower());pages=math.ceil(len(rows)/28)
 for page in range(pages):
  key='bms_owned_'+cat+('' if page==0 else '_'+str(page+1));m=menu(categories[cat][0]+(f' ({page+1}/{pages})' if pages>1 else ''))
  m['items']['back']=action(49,'&bCategories','ARROW',['[openguimenu] bms_owned_cosmetics'])
  if page>0:m['items']['previous']=action(45,'&bPrevious Page','ARROW',['[openguimenu] bms_owned_'+cat+('' if page==1 else '_'+str(page))])
  if page<pages-1:m['items']['next']=action(52,'&bNext Page','ARROW',['[openguimenu] bms_owned_'+cat+'_'+str(page+2)])
  for (cid,d,name),slot in zip(rows[page*28:(page+1)*28],slots):
   item=d['item'];material=item['material']
   e={'slot':slot,'material':'itemsadder-'+material[len('itemsadder:'):] if material.startswith('itemsadder:') else material,'priority':1,'display_name':'&b'+name,'lore':['&aOwned','&7Equipped: &f%hmccosmetics_equipped_'+cid+'%','','&aLeft-click: equip','&eRight-click: remove '+d['slot'].lower()],'update':True,
      'view_requirement':{'requirements':{'owned':{'type':'has permission','permission':d['permission']}}},
      'left_click_requirement':{'requirements':{'owned':{'type':'has permission','permission':d['permission']}}},
      'left_click_commands':['[player] hmccosmetics:hmccosmetics apply '+cid,'[refresh]'],
      'right_click_commands':['[player] hmccosmetics:hmccosmetics unapply '+d['slot'],'[refresh]']}
   if item.get('model-data'):e['model_data']=item['model-data']
   if item.get('model-id'):e['item_model']=item['model-id']
   m['items'][cid]=e;count+=1
  files[key]=m
assert count==139
for name,m in files.items():(out/(name+'.yml')).write_text(yaml.safe_dump(m,sort_keys=False,allow_unicode=True),encoding='utf-8')
configraw=(root/'deluxemenus-config.yml').read_bytes();config=yaml.safe_load(configraw)
assert not (set(files)&set(config['gui_menus']))
config['gui_menus'].update({name:{'file':'bms_owned/'+name+'.yml'} for name in files})
(root/'deluxemenus-owned-updated.yml').write_text(yaml.safe_dump(config,sort_keys=False,allow_unicode=True),encoding='utf-8')
print('Generated',len(files),'menus with 139 permission-filtered cosmetics.')

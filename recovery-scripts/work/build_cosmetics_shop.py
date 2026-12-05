import json,re,copy,math
from pathlib import Path
from collections import defaultdict
import yaml

root=Path('work/cosmetics-shop')
catalogue=json.loads((root/'catalogue.json').read_text())
cache=yaml.safe_load((root/'ia-cache.yml').read_bytes())
lookup={key:(material,value) for material,entries in cache.items() if isinstance(entries,dict) for key,value in entries.items()}
prefix='market/premiums/cosmetics'
categories={
 'hats':('Hats & Headwear','LEATHER_HELMET',500),
 'backpacks':('Backpacks','CHEST',800),
 'wings':('Wings','ELYTRA',900),
 'offhand':('Offhand Cosmetics','SHIELD',650),
 'balloons':('Balloons','LEAD',1000),
 'armor':('Armor Cosmetics','DIAMOND_CHESTPLATE',750),
}
groups=defaultdict(list);collections=defaultdict(list)
labels={
 'bms_cosmetic_packv1':'Cosmetics Bundle Vol 1','bms_cosmetic_packv2':'Cosmetics Bundle Vol 2',
 'bms_crown_set':'Royal Crowns','bms_dark_fantasy_v4':'Dark Fantasy Vol 4','bms_glitchbunny_yone':'Yone',
 'bms_yungwilder_halloween':'Yungwilder Halloween','defaultcosmetics':'Original Cosmetics',
 'ero_character_costume_v2':'Character Costumes Vol 2','ero_spellcaster_costume':'Spellcaster Costumes',
}
def clean(s):return re.sub(r'<[^>]+>|§[0-9a-fklmnor]|&[0-9a-fklmnor]','',s,flags=re.I).strip()
for filename,rows in catalogue.items():
 collection=filename[:-4]
 label=labels.get(collection,collection.removeprefix('lanshan_cos_').replace('_',' ').title())
 labels[collection]=label
 for cid,data in rows.items():
  slot=data['slot'];name=clean(data['item'].get('name',cid.replace('_',' ').title()))
  category={'HELMET':'hats','OFFHAND':'offhand','BALLOON':'balloons','CHESTPLATE':'armor','LEGGINGS':'armor','BOOTS':'armor','BACKPACK':'backpacks'}[slot]
  if slot=='BACKPACK' and 'wing' in (cid+' '+name).lower():category='wings'
  row={'id':cid,'data':data,'name':name,'collection':collection,'category':category,'price':categories[category][2]}
  groups[category].append(row);collections[collection].append(row)

def link(slot,name,target,material='ARROW',lore=None):
 return {'slot':slot,'material':material,'display_name':name,'lore':lore or [],'click_commands':['[openmenu] '+target]}
def menu(title,back):
 return {'menu_title':'|ab_node||ab_foam|'+title,'size':54,'items':{
  'filler':{'slots':['0-53'],'material':'BLACK_STAINED_GLASS_PANE','display_name':' '},
  'border':{'slots':['0-8','45-53'],'material':'CYAN_STAINED_GLASS_PANE','display_name':' '},
  'wallet':{'slot':4,'material':'NETHER_STAR','display_name':'|ab_foam|&l'+title,'lore':['|ab_slate|Shards |ab_sep||ab_glow|%pixelprofiler_currency_shard_formatted%','&7Permanent cosmetic unlocks.','&7Left-click to buy; right-click to equip owned.']},
  'back':link(49,'|ab_back|',back),
  'wardrobe':{'slot':50,'material':'ARMOR_STAND','display_name':'&bMy Cosmetics','lore':['&7Equip or remove owned cosmetics.'],'click_commands':['[close]','[player] hmccosmetics:hmccosmetics']},
 }}
def icon(data):
 item=data['item'];mat=item['material']
 if mat.startswith('itemsadder:'):
  material,cmd=lookup[mat[len('itemsadder:'):]]
  return {'material':material,'custom-model-data':cmd}
 result={'material':mat}
 if item.get('model-data'):result['custom-model-data']=item['model-data']
 if item.get('model-id'):
  result['item']={'==':'org.bukkit.inventory.ItemStack','v':4890,'type':mat,'meta':{'==':'ItemMeta','meta-type':'UNSPECIFIC','item-model':item['model-id']}}
 return result
def entry(row,slot):
 data=row['data'];name=row['name'];permission=data['permission'];price=row['price'];cid=row['id']
 result={'slot':slot,**icon(data),'display_name':'|ab_glow|&l'+name,'lore':[
  '&8'+labels[row['collection']]+' · '+categories[row['category']][0],
  '&7Price: &b'+str(price)+' Shards','&7Owned: &f%hmccosmetics_unlocked_'+cid+'%',
  '&7Permanent unlock for this cosmetic.','', '&aLeft-click: buy','&bRight-click: equip if owned',
 ]}
 deny=['[message] &eYou already own this cosmetic. Right-click to equip it.','[sound] ENTITY_VILLAGER_NO 1 1']
 result['left_click_requirement']={'requirements':{
  'not_already_owned':{'type':'!has_permission','output':permission,'deny_commands':deny},
  'has_shards':{'type':'>=','input':'%pixelprofiler_currency_shard%','output':str(price),'deny_commands':['[message] &cYou need '+str(price)+' Shards. You have %pixelprofiler_currency_shard_formatted%&c.','[sound] ENTITY_VILLAGER_NO 1 1']},
 }}
 result['left_click_commands']=['[close]','[console] picurrency take %player_name% shard '+str(price),'[console] lp user %player_name% permission set '+permission+' true','[sound] ENTITY_PLAYER_LEVELUP 1 1.2','[message] &aUnlocked '+name+' permanently! Equip it from /cosmetics or right-click it in the shop.']
 result['right_click_requirement']={'requirements':{'owned':{'type':'has_permission','output':permission,'deny_commands':['[message] &eBuy this cosmetic with left-click first.','[sound] ENTITY_VILLAGER_NO 1 1']}}}
 result['right_click_commands']=['[close]','[player] hmccosmetics:hmccosmetics apply '+cid,'[sound] UI_BUTTON_CLICK 1 1']
 return result
files={}
def add(path,d):files[path+'.yml']=yaml.safe_dump(d,sort_keys=False,allow_unicode=True).encode()
slots=[r*9+c for r in range(1,5) for c in range(1,8)]
def pages(rows,path,title,back):
 rows=sorted(rows,key=lambda x:(labels[x['collection']],x['name']))
 count=math.ceil(len(rows)/len(slots))
 for page in range(count):
  here=path+('' if page==0 else '_'+str(page+1))
  d=menu(title+(f' ({page+1}/{count})' if count>1 else ''),back)
  if page>0:d['items']['previous']=link(45,'&bPrevious Page',path+('' if page==1 else '_'+str(page)))
  if page<count-1:d['items']['next']=link(53,'&bNext Page',path+'_'+str(page+2))
  for row,slot in zip(rows[page*28:(page+1)*28],slots):d['items'][row['id']]=entry(row,slot)
  add(here,d)
hub=menu('Cosmetics','market/premiums')
for cat,slot in zip(categories,[20,21,22,23,24,31]):
 title,mat,price=categories[cat];rows=groups[cat]
 hub['items'][cat]=link(slot,'|ab_glow|&l'+title,prefix+'/'+cat,mat,[f'&7{len(rows)} individual cosmetics',f'&7Price per cosmetic: &b{price} Shards','&7Permanent unlocks.','', '|ab_click|'])
 pages(rows,prefix+'/'+cat,title,prefix)
hub['items']['collections']=link(29,'&d&lBrowse Collections',prefix+'/collections','BOOK',['&7Browse all '+str(len(collections))+' installed collections.','&7Each cosmetic is purchased individually.','', '|ab_click|'])
add(prefix,hub)
collectionmenu=menu('Cosmetic Collections',prefix)
for (collection,rows),slot in zip(collections.items(),slots):
 collectionmenu['items'][collection]=link(slot,'|ab_glow|&l'+labels[collection],prefix+'/collection_'+collection,icon(rows[0]['data'])['material'],[f'&7{len(rows)} cosmetics','&7Individual prices: &b500–1,000 Shards','', '|ab_click|'])
 pages(rows,prefix+'/collection_'+collection,labels[collection],prefix+'/collections')
add(prefix+'/collections',collectionmenu)
hubpath=root/'PixelProfiler__shops__market__premiums.yml'
before=hubpath.read_bytes();premium=yaml.safe_load(before)
assert 'cosmetics_category' not in premium['items']
assert 38 not in [v.get('slot') for v in premium['items'].values()]
new=link(38,'|ab_glow|&lCosmetics',prefix,'LEATHER_HELMET',['&7Hats, backpacks, wings, offhand,','&7balloons and armor cosmetics.','&7Browse all 139 cosmetics by category or collection.','&7Permanent unlocks: &b500–1,000 Shards','', '|ab_click|'])
# Append one item under the existing items mapping, preserving all original bytes.
addition=yaml.safe_dump({'cosmetics_category':new},sort_keys=False,allow_unicode=True)
modified=before+b'\n'+''.join('  '+line+'\n' if line else '\n' for line in addition.splitlines()).encode()
expected=copy.deepcopy(premium);expected['items']['cosmetics_category']=new
assert yaml.safe_load(modified)==expected
additions=root/'generated';additions.mkdir(exist_ok=True)
for name,raw in files.items():
 path=additions/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_bytes(raw)
(root/'premium-updated.yml').write_bytes(modified)
(root/'manifest.json').write_text(json.dumps({'categories':{k:len(v) for k,v in groups.items()},'prices':{k:v[2] for k,v in categories.items()},'cosmetics':139,'collections':len(collections),'files':list(files)},indent=2))
# Validate every cosmetic has exactly one category listing, identical permission in both checks,
# no charge on right-click, and its full source catalogue counterpart.
listed=[]
for category,rows in groups.items():
 for row in rows:
  e=entry(row,10);assert e['left_click_requirement']['requirements']['not_already_owned']['output']==e['right_click_requirement']['requirements']['owned']['output']
  assert not any('picurrency' in c for c in e['right_click_commands'])
  assert 500<=row['price']<=1000
  listed.append(row['id'])
assert len(listed)==len(set(listed))==139
print((root/'manifest.json').read_text())

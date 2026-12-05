from collections import defaultdict
from io import BytesIO
import json
from pathlib import Path
import re
from zipfile import ZIP_DEFLATED, ZipFile

from PIL import Image
import yaml


ROOT = Path('G:/BMS/Custom Resource/More More New')
YONE = Path('C:/Users/Kaiser-Fahim/Downloads/glitchbunny_leagueoflegend_yone/glitchbunny_leagueoflegend_yone_v0.1')
VOLYA = ROOT / "Volya's MMORPG HUD Bundle/Volya's Skill Casting HUD/MythicHUD/textures/assets/skill_casting_bar"
PACKS = {
    'bms_samus_rpg1': ROOT / 'samus2002_RPG_ITEMS_VOL_1_PACK_v1.0',
    'bms_samus_rpg2': ROOT / 'RPG Items Volume 2',
    'bms_samus_essentials2': ROOT / 'samus2002_RPG_ESSENTIALS_VOL2',
}
HUD = 'bms_weapon_casting'
BRIDGE = 'bms_weapon_cooldowns'
SKIP = re.compile(r'^(?:waystone(?:_|$)|scroll_(?:return|teleport)(?:_|$))', re.I)
HUD_ROOT = f'MythicHUD/source-pack/assets/mythichud/textures/assets/{HUD}'
FILES = {}


def add(path, data):
    if path in FILES:
        assert FILES[path] == data, path
    FILES[path] = data


def add_yaml(path, data):
    encoded = yaml.safe_dump(data, allow_unicode=True, sort_keys=False, width=1000).encode()
    assert yaml.safe_load(encoded) == data
    add(path, encoded)


def add_json(path, data):
    add(path, json.dumps(data, ensure_ascii=False, separators=(',', ':')).encode())


def model_source(root):
    return root / 'resourcepack (for players)/assets/minecraft'


def convert_assets(namespace, root):
    assets = model_source(root)
    base = f'ItemsAdder/contents/{namespace}/resourcepack/assets/{namespace}'
    model_map = {}
    for override in (assets / 'models/item').glob('*.json'):
        contents = json.loads(override.read_text(encoding='utf-8-sig'))
        for entry in contents.get('overrides', []):
            location = entry['model']
            name = location.rsplit('/', 1)[1]
            if SKIP.match(name):
                continue
            material = override.stem.upper()
            identifier = entry['predicate']['custom_model_data']
            assert (material, identifier) not in model_map
            model_map[material, identifier] = name
            model = json.loads((assets / 'models' / f'{location}.json').read_text(encoding='utf-8-sig'))
            for key, ref in model['textures'].items():
                if ref.startswith('#'):
                    continue
                texture = ref.rsplit('/', 1)[-1]
                source = assets / 'textures' / f'{ref}.png'
                add(f'{base}/textures/item/{texture}.png', source.read_bytes())
                emissive = source.with_stem(source.stem + '_e')
                if emissive.is_file():
                    add(f'{base}/textures/item/{texture}_e.png', emissive.read_bytes())
                model['textures'][key] = f'{namespace}:item/{texture}'
            add_json(f'{base}/models/item/{name}.json', model)
            add_json(f'{base}/items/{name}.json', {'model': {'type': 'minecraft:model', 'model': f'{namespace}:item/{name}'}})
    return model_map


def read_sections(folder, essentials):
    result = {}
    for kind in ('Items', 'Mobs', 'Skills'):
        candidates = list((folder / kind).glob('*.yml'))
        assert len(candidates) == 1
        data = yaml.safe_load(candidates[0].read_text(encoding='utf-8-sig'))
        result[kind] = {key: value for key, value in data.items() if not essentials or not SKIP.match(key)}
    return result


def rename_references(value, ids, models):
    if isinstance(value, list):
        return [rename_references(item, ids, models) for item in value]
    if not isinstance(value, str):
        return value
    value = re.sub(r'(?i)(\b(?:mid|model|modelid)=)([a-z0-9_]+)', lambda m: m[1] + models.get(m[2].lower(), m[2]), value)
    value = re.sub(r'(?<![\w:-])([\w-]+)(?![\w:-])', lambda m: ids.get(m[1], m[1]), value)
    value = re.sub(r'((?:particle|p)=)(?:reddust|redstone)(?=[;}])', r'\1dust', value, flags=re.I)
    value = re.sub(r'((?:particle|p)=)block_crack(?=[;}])', r'\1block', value, flags=re.I)
    value = re.sub(r'(potion\{(?:type|t)=)(SLOW|INCREASE_DAMAGE|JUMP|DAMAGE_RESISTANCE)(?=[;}])', lambda m: m[1] + {'SLOW':'SLOWNESS','INCREASE_DAMAGE':'STRENGTH','JUMP':'JUMP_BOOST','DAMAGE_RESISTANCE':'RESISTANCE'}[m[2]], value)
    return value


def convert_pack(namespace, root):
    essentials = namespace.endswith('essentials2')
    folder = root / ('MythicMobs' if essentials else 'MythicMobs (For Crucible)')
    sections = read_sections(folder, essentials)
    model_map = convert_assets(namespace, root)
    prefix = namespace.upper() + '_'
    ids = {key: prefix + key for group in sections.values() for key in group}
    blueprints = [p for p in (root / 'ModelEngine/blueprints').glob('*.bbmodel') if not essentials or not SKIP.match(p.stem)]
    models = {p.stem: f'{namespace}_{p.stem}' for p in blueprints}
    for blueprint in blueprints:
        add(f'ModelEngine/blueprints/{models[blueprint.stem]}.bbmodel', blueprint.read_bytes())
    base = f'MythicMobs/packs/{namespace}'
    add_yaml(f'{base}/packinfo.yml', {'Name':namespace,'Version':'1.0'})
    installed = {}
    for kind, contents in sections.items():
        for key, definition in contents.items():
            for field in ('Skills','Conditions','TargetConditions','TriggerConditions','OnCooldownSkill','OnFailSkill','Drops','Equipment','ItemHead','ItemHand'):
                if field in definition:
                    definition[field] = rename_references(definition[field], ids, models)
            if kind == 'Items':
                material = definition.get('Id', definition.get('Material')).upper()
                item_model = model_map[material, int(definition.pop('Model'))]
                definition.setdefault('Options', {})['ItemModel'] = f'{namespace}:{item_model}'
                if key in PROFILES:
                    trigger = f'skill{{s=BMS_WeaponHUD_{key}}} @self'
                    definition.setdefault('Skills', []).extend(f'{trigger} ~{event}' for event in ('onHold','onTimer:5'))
        renamed = {ids[key]: definition for key, definition in contents.items()}
        installed[kind] = renamed
        add_yaml(f'{base}/{kind}/{namespace}_{kind.lower()}.yml', renamed)
    serialized = yaml.safe_dump(installed)
    assert not re.search(r'\bmmocore\b', serialized, re.I), namespace
    return ids, installed, models


def ability(icon, control, *skills):
    return icon, control, skills


PROFILES = {
    'BMS_Yone_Sword': [ability('yone_auto','LMB','BMS_Yone_Auto_Attack','BMS_Yone_Auto_Attack_2'), ability('yone_mortal','RMB','BMS_Yone_Mortal_Steel','BMS_Yone_Mortal_Steel_2','BMS_Yone_Mortal_Steel_3'), ability('yone_cleave','Shift+LMB','BMS_Yone_Spirit_Cleave'), ability('yone_soul','2x Shift','BMS_Yone_Soul_Unbound_Stack'), ability('yone_fate','Shift+RMB','BMS_Yone_Fate_Sealed')],
    'VAMPIRIC_TOME': [ability('blood_drinker','Passive','Blood_Drinker_HEAL')],
    'STATIC_SEEKER': [ability('arc','LMB','Arc'),ability('spark_shot','RMB','Spark_Shot')],
    'EBONCHILL': [ability('glacial_quills','LMB','Glacial_Quills'),ability('cryo_beam','RMB','Cryo_Beam')],
    'CRESENT_BLADE': [ability('moonlit_edge','LMB','Moonlit_Edge'),ability('lunar_rush','RMB','Lunar_Rush')],
    'EYE_OF_ABYSS': [ability('oceanborne','Passive')],
    'BATTLEDANCER': [ability('pathfinder','Passive'),ability('basher','F','Basher')],
    'LIGHTBINDER': [ability('convergence','On damage','Convergence'),ability('incinerator','Shift > RMB','Incinerator')],
    'GHOST_FANG': [ability('ghostblades','LMB','Ghostblades'),ability('whispering_talon','RMB','Whispering_Talon')],
    'TERRA_WARHAMMER': [ability('earth_pound','LMB','Earth_Pound'),ability('earthquake','RMB','Earthquake')],
}


def variable(name, value, kind='STRING'):
    return f'setvariable{{var=caster.bmswh{name.replace("_", "")};value="{value}";type={kind};duration=14}} @self'


def build_bridge(installed_ids, known_skills):
    bridge = {}
    for item, abilities in PROFILES.items():
        full_item = installed_ids.get(item, item)
        lines = [variable('active', 'yes')]
        for index in range(1,6):
            icon, control, skills = abilities[index-1] if index<=len(abilities) else ('none','',())
            lines.extend([variable(f'icon_{index}',icon),variable(f'control_{index}',control or '-')])
            skills = tuple(installed_ids.get(skill, skill) for skill in skills)
            assert all(s in known_skills for s in skills), (item,skills)
            cooldown = f'<caster.skill.{skills[0]}.cooldown>' if skills else '0'
            lines.append(variable(f'cd_{index}',cooldown,'FLOAT'))
            for branch in skills[1:]:
                cooldown=f'<caster.skill.{branch}.cooldown>'
                lines.append(variable(f'cd_{index}',cooldown,'FLOAT') + f' ?comparevalues{{value1={cooldown};operator=>;value2=<caster.var.bmswhcd{index}>;type=FLOAT}}')
            if icon=='cryo_beam':
                lines.append(variable(f'cd_{index}','<caster.var.bmswhcryo|0>','FLOAT'))
        bridge[f'BMS_WeaponHUD_{item}']={'Conditions':[f'holding{{m={full_item}}} true'],'Skills':lines}
    bridge['BMS_WeaponHUD_CryoCooldown']={'Skills':[variable('cryo','<skill.var.aura-duration-millis> / 1000','FLOAT')]}
    add_yaml(f'MythicMobs/packs/{BRIDGE}/packinfo.yml',{'Name':BRIDGE,'Version':'1.0'})
    add_yaml(f'MythicMobs/packs/{BRIDGE}/Skills/bms_weapon_cooldowns.yml',bridge)


def icon_16(path):
    with Image.open(path) as src:
        image=src.convert('RGBA')
    if image.size!=(16,16):
        image=image.crop(image.getbbox())
        image.thumbnail((16,16),Image.Resampling.LANCZOS)
        canvas=Image.new('RGBA',(16,16))
        canvas.alpha_composite(image,((16-image.width)//2,(16-image.height)//2))
        image=canvas
    stream=BytesIO()
    image.save(stream,format='PNG',optimize=True)
    return stream.getvalue()


def build_hud():
    wanted={icon for profile in PROFILES.values() for icon,_,_ in profile}
    for filename in ('border_skill.png','icon_cooldown.png','no_skill.png'):
        add(f'{HUD_ROOT}/{filename}',(VOLYA/filename).read_bytes())
    yone_textures=YONE/'Resourcepack File/Yone Pack/assets/minecraft/textures/glitchbunny/leagueoflegend/yone'
    yone_icons={'yone_auto':'yone_auto_attack_2','yone_mortal':'yone_mortal_steel_5','yone_cleave':'yone_spirit_cleave_2','yone_soul':'yone_mask','yone_fate':'yone_fate_sealed_4'}
    for name in sorted(wanted):
        if name in yone_icons:
            icon=yone_textures/f'{yone_icons[name]}.png'
        else:
            matches=[p for root in PACKS.values() for p in (model_source(root)/'textures').rglob(f'icon_{name}.png')]
            assert len(matches)==1, (name,matches)
            icon=matches[0]
        add(f'{HUD_ROOT}/icon_{name}.png',icon_16(icon))
    layers={}
    for i in range(1,6):
        x=27*(i-1)
        icon=f'%mythic_var_bmswhicon{i}%'
        cd=f'%mythic_var_bmswhcd{i}%'
        control=f'%mythic_var_bmswhcontrol{i}%'
        shown=[f'placeholder{{ph={icon};v=none}} false hide']
        cooling=shown+[f'placeholder{{ph={cd};v=0;o=>}} true hide']
        icons=sorted({profile[i-1][0] for profile in PROFILES.values() if len(profile)>=i})
        choose_texture=[f'placeholder{{ph={icon};v={name}}} true texture assets/{HUD}/icon_{name}' for name in icons]
        layers[f'border_{i}']={'texture':{'path':f'assets/{HUD}/border_skill.png'},'offset':{'x':x,'y':0},'conditions':shown}
        layers[f'icon_{i}']={'texture':{'path':f'assets/{HUD}/no_skill.png'},'offset':{'x':x+2,'y':-2},'conditions':shown+choose_texture}
        layers[f'key_{i}']={'text':f'<white>{control}','font':'default','scale':0.55,'align':'center','outlined':True,'offset':{'x':x+10,'y':-18},'conditions':shown}
        layers[f'cooldown_mask_{i}']={'texture':{'path':f'assets/{HUD}/icon_cooldown.png'},'offset':{'x':x+2,'y':-2},'conditions':cooling}
        layers[f'cooldown_text_{i}']={'text':f'<white>{cd}','font':'default','scale':0.7,'align':'center','outlined':True,'offset':{'x':x+10,'y':-7},'conditions':cooling}
    add_yaml(f'MythicHUD/hud_assets/hud/{HUD}.yml',{HUD:{'conditions':['placeholder{ph=%mythic_var_bmswhactive%;v=yes} true hide'],'layers':layers}})


def main():
    installed_ids={}
    known_skills=set(yaml.safe_load(Path('work/rpg-live-yone-skills.yml').read_bytes()))
    for namespace,root in PACKS.items():
        ids,converted,models=convert_pack(namespace,root)
        installed_ids.update(ids)
        known_skills.update(converted['Skills'])
        print(namespace, f'{len(converted["Items"])} items, {len(models)} blueprints')
    build_bridge(installed_ids,known_skills)
    build_hud()
    with ZipFile('work/bms-rpg-additions.zip','w',ZIP_DEFLATED) as archive:
        for path,data in sorted(FILES.items()):
            archive.writestr(path,data)
    with ZipFile('work/bms-rpg-additions.zip') as archive:
        assert archive.testzip() is None
    print(f'{len(FILES)} files prepared across {len({str(Path(path).parent) for path in FILES})} directories.')


if __name__=='__main__':
    main()

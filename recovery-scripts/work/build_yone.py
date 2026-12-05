import json
import re
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

import yaml


source = Path('C:/Users/Kaiser-Fahim/Downloads/glitchbunny_leagueoflegend_yone/glitchbunny_leagueoflegend_yone_v0.1')
assets = source / 'Resourcepack File/Yone Pack/assets'
legacy = assets / 'minecraft'
old_prefix = 'glitchbunny/leagueoflegend/yone/'
namespace = 'bms_glitchbunny_yone'
pack_path = f'ItemsAdder/contents/{namespace}/resourcepack/assets/{namespace}'
mythic_path = f'MythicMobs/packs/{namespace}'
files = {}


def add_json(path, data):
    files[path] = (json.dumps(data, ensure_ascii=False, separators=(',', ':')) + '\n').encode()


def add_yaml(path, data):
    files[path] = yaml.safe_dump(data, allow_unicode=True, sort_keys=False).encode()


overrides = json.loads((legacy / 'models/item/bowl.json').read_text())['overrides']
models = {entry['predicate']['custom_model_data']: entry['model'].removeprefix(old_prefix) for entry in overrides}
assert set(models) == set(range(3000, 3037))
for name in models.values():
    model = json.loads((legacy / 'models' / old_prefix / f'{name}.json').read_text())
    assert 'parent' not in model
    for key, ref in model['textures'].items():
        if ref.startswith('#'):
            continue
        assert ref.startswith(old_prefix), ref
        texture = ref.removeprefix(old_prefix)
        files[f'{pack_path}/textures/item/{texture}.png'] = (legacy / 'textures' / f'{ref}.png').read_bytes()
        model['textures'][key] = f'{namespace}:item/{texture}'
    add_json(f'{pack_path}/models/item/{name}.json', model)
    add_json(f'{pack_path}/items/{name}.json', {'model': {'type': 'minecraft:model', 'model': f'{namespace}:item/{name}'}})

sound_definitions = json.loads((assets / 'glitchbunny/yone/sounds.json').read_text())
sound_names = {}
new_sounds = {}
for event, definition in sound_definitions.items():
    name = event.rsplit('.', 1)[-1]
    sound_names[event] = f'{namespace}:{name}'
    sounds = []
    for sound in definition['sounds']:
        assert sound.startswith(old_prefix), sound
        sound_name = sound.removeprefix(old_prefix)
        files[f'{pack_path}/sounds/{sound_name}.ogg'] = (legacy / 'sounds' / f'{sound}.ogg').read_bytes()
        sounds.append(f'{namespace}:{sound_name}')
    new_sounds[name] = {'sounds': sounds}
add_json(f'{pack_path}/sounds.json', new_sounds)

mythic_source = source / 'MythicMobs/Packs/GlitchBunny'
for folder, file in [('Items', 'Yone_Items.yml'), ('Mobs', 'Yone_Mobs.yml'), ('Skills', 'Yone_Skills.yml')]:
    original = (mythic_source / folder / file).read_text(encoding='utf-8-sig')
    updated = re.sub(r'\bYone_(?=[A-Z])', 'BMS_Yone_', original)
    updated = updated.replace('mid=yone_soul_unbound', f'mid={namespace}_soul_unbound')
    updated = re.sub(r'(?<=s=)glitchbunny\.leagueoflegend\.yone\.[a-z0-9_]+', lambda match: sound_names[match[0]], updated)
    updated = re.sub(r'particle=(?:redstone|reddust)(?=[;}])', 'particle=dust', updated)
    for old, new in [('JUMP', 'JUMP_BOOST'), ('SLOW', 'SLOWNESS'), ('DAMAGE_RESISTANCE', 'RESISTANCE')]:
        updated = updated.replace(f'potion{{type={old};', f'potion{{type={new};')
    if folder == 'Items':
        updated = re.sub(r'^  Model: (\d+)$', lambda match: f'  Options:\n    ItemModel: {namespace}:{models[int(match[1])]}', updated, flags=re.M)
    before = yaml.safe_load(original)
    after = yaml.safe_load(updated)
    assert len(before) == len(after), file
    files[f'{mythic_path}/{folder}/{file}'] = updated.encode()

model_path = source / 'ModelEngine/blueprints/yone_soul_unbound.bbmodel'
files[f'ModelEngine/blueprints/{namespace}_soul_unbound.bbmodel'] = model_path.read_bytes()

cosmetics = {}
for name, slot, display, model in [('mask', 'HELMET', 'Yone Mask', 'yone_mask'), ('sword', 'OFFHAND', 'Yone Sword', 'yone_sword_2'), ('skirt', 'BACKPACK', 'Yone Skirt', 'yone_skirt')]:
    cosmetic_id = f'{namespace}_{name}'
    cosmetics[cosmetic_id] = {
        'slot': slot,
        'permission': f'hmccosmetics.{cosmetic_id}',
        'item': {'material': 'BOWL', 'model-id': f'{namespace}:{model}', 'name': f'<white>{display}', 'amount': 1},
    }
add_yaml(f'HMCCosmetics/cosmetics/{namespace}.yml', cosmetics)

with ZipFile('work/live-pack.zip') as live:
    live_names = set(live.namelist())
    new_names = {path.removeprefix(f'ItemsAdder/contents/{namespace}/resourcepack/') for path in files if path.startswith(pack_path)}
    assert not live_names.intersection(new_names)
    assert not any(f'/{namespace}/' in path for path in live_names)

with ZipFile('work/bms-yone-26-2-additions.zip', 'w', ZIP_DEFLATED) as archive:
    for path, data in sorted(files.items()):
        archive.writestr(path, data)
    assert archive.testzip() is None
print(f'{len(files)} new files, {len(models)} item definitions, {len(sound_names)} sound events, {len(cosmetics)} cosmetic definitions')

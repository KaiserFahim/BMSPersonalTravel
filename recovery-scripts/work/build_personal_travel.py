import copy
import json
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

import yaml


ROOT = Path('G:/BMS/Custom Resource/More More New/samus2002_RPG_ESSENTIALS_VOL2')
ASSETS = ROOT / 'resourcepack (for players)/assets/minecraft'
NS = 'bms_samus_essentials2'
MM = 'MythicMobs/packs/bms_personal_travel'
BASE = f'ItemsAdder/contents/{NS}/resourcepack/assets/{NS}'
CMD = 'bmspersonaltravel:bmstravel'
ACTIVATE = f'command{{c="{CMD} activate <target.name> <caster.uuid>"}} @trigger ~onInteract'


def yaml_bytes(obj):
    data = yaml.safe_dump(obj, sort_keys=False, allow_unicode=True, width=1000).encode()
    assert yaml.safe_load(data) == obj
    return data


def json_bytes(obj):
    return json.dumps(obj, separators=(',', ':'), ensure_ascii=False).encode()


def build():
    files = {}
    items = {}
    for name, action, lore in [('scroll_return', 'return', 'Returns you to your last visited personal Waystone.'),
                               ('scroll_teleport', 'menu', 'Choose one of your placed Waystones.')]:
        model = json.loads((ASSETS / 'models' / f'rpg_essentials_2_model/{name}.json').read_text(encoding='utf-8-sig'))
        for key, ref in model['textures'].items():
            if ref.startswith('#'):
                continue
            filename = ref.rsplit('/', 1)[1]
            source = ASSETS / 'textures' / f'{ref}.png'
            files[f'{BASE}/textures/item/{filename}.png'] = source.read_bytes()
            emissive = source.with_stem(source.stem + '_e')
            if emissive.is_file():
                files[f'{BASE}/textures/item/{filename}_e.png'] = emissive.read_bytes()
            model['textures'][key] = f'{NS}:item/{filename}'
        files[f'{BASE}/models/item/{name}.json'] = json_bytes(model)
        files[f'{BASE}/items/{name}.json'] = json_bytes({'model': {'type': 'minecraft:model', 'model': f'{NS}:item/{name}'}})
        title = 'Return Scroll' if action == 'return' else 'Teleport Scroll'
        items[f'BMS_PERSONAL_TRAVEL_{title.upper().replace(" ", "_")}'] = {
            'Id': 'FEATHER', 'Display': f'<gold>{title}', 'Lore': [f'<gray>{lore}', '<yellow>Right-click to use.'],
            'Options': {'ItemModel': f'{NS}:{name}'},
            'Skills': [f'command{{c="{CMD} {action} <caster.name>"}} @self ~onUse'],
        }
    slots = {
        'WAYSTONE_1': ('Waystone 1', 'AMETHYST_SHARD'),
        'WAYSTONE_2': ('Waystone 2', 'ECHO_SHARD'),
        'PORTAL_A_1': ('Portal A · End 1', 'PRISMARINE_SHARD'),
        'PORTAL_A_2': ('Portal A · End 2', 'PRISMARINE_CRYSTALS'),
        'PORTAL_B_1': ('Portal B · End 1', 'BLAZE_POWDER'),
        'PORTAL_B_2': ('Portal B · End 2', 'MAGMA_CREAM'),
    }
    for slot, (title, material) in slots.items():
        items[f'BMS_PERSONAL_TRAVEL_{slot}'] = {
            'Id': material, 'Display': f'<gold>{title} Placer',
            'Lore': ['<gray>Right-click a clear floor to place or move your anchor.', '<gray>Reusable. Bound to your own travel network.'],
            'Skills': [f'command{{c="{CMD} place <caster.name> {slot}"}} @self ~onUse'],
        }
    old_mobs = yaml.safe_load((ROOT / 'MythicMobs/Mobs/rpg_essentials_2_mobs.yml').read_text(encoding='utf-8-sig'))
    mobs = {}
    for index in (1, 2):
        name = f'Waystone_{index}'
        template = copy.deepcopy(old_mobs[name])
        template['Options']['HasGravity'] = False
        template['Skills'] = [f'model{{mid={NS}_waystone;n=false;d=false}} @self ~onSpawn', ACTIVATE]
        mobs['BMS_PERSONAL_TRAVEL_' + name] = template
    files[f'{MM}/packinfo.yml'] = yaml_bytes({'Name': 'bms_personal_travel', 'Version': '1.0'})
    files[f'{MM}/Items/personal_travel_items.yml'] = yaml_bytes(items)
    files[f'{MM}/Mobs/personal_travel_mobs.yml'] = yaml_bytes(mobs)
    files[f'ModelEngine/blueprints/{NS}_waystone.bbmodel'] = (ROOT/'ModelEngine/blueprints/waystone.bbmodel').read_bytes()
    files['BMSPersonalTravel-1.0.0.jar'] = Path('work/BMSPersonalTravel-1.0.0.jar').read_bytes()
    assert len(items) == 8 and len(mobs) == 2
    with ZipFile('work/bms-personal-travel-additions.zip','w',ZIP_DEFLATED) as archive:
        for name, data in files.items():
            archive.writestr(name,data)
        assert archive.testzip() is None
    print(f'Prepared {len(items)} items, {len(mobs)} Waystone models, and {len(files)} additive files.')


if __name__ == '__main__':
    build()

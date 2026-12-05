import hashlib
import json
from io import BytesIO
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path, PurePosixPath
from zipfile import ZIP_DEFLATED, ZipFile

import yaml

from rpg_panel import call, create_folder, download, listing, read, write, upload_new


LOCAL = Path('work/remove-samus')
BACKUP = '/bms_backups/samus-removal-20261125'
ESS = 'bms_samus_essentials2'
MM = '/plugins/MythicMobs/packs/'
IA = '/plugins/ItemsAdder/contents/'
MODELS = '/plugins/ModelEngine/blueprints'
HUD = '/plugins/MythicHUD/hud_assets/hud/bms_weapon_casting.yml'
BRIDGE = MM + 'bms_weapon_cooldowns/Skills/bms_weapon_cooldowns.yml'
ICONS = '/plugins/MythicHUD/source-pack/assets/mythichud/textures/assets/bms_weapon_casting'
KEEP_MODELS = {ESS + '_' + name for name in ('portal', 'portal_round', 'waystone')}


def ensure(path):
    p = PurePosixPath(path)
    if p.name not in listing(p.parent):
        create_folder(path)


def move(source, destination):
    assert source.startswith('/plugins/'), source
    assert destination.startswith(BACKUP + '/'), destination
    call('PUT', '/files/rename', json={'root': '/', 'files': [
        {'from': source.lstrip('/'), 'to': destination.lstrip('/')}]})


def yaml_bytes(data):
    return yaml.safe_dump(data, sort_keys=False, allow_unicode=True, width=1000).encode()


def snapshot_tree(root):
    result = {}
    for name, info in listing(root).items():
        assert not info.get('is_symlink'), root + '/' + name
        p = root + '/' + name
        if info['is_file']:
            result[p] = hashlib.sha256(read(p)).hexdigest()
        else:
            result.update(snapshot_tree(p))
    return result


def main():
    LOCAL.mkdir(exist_ok=True)
    if (LOCAL/'protected-hashes.json').exists():
        preserved = json.loads((LOCAL/'protected-hashes.json').read_text())
    else:
        preserved = {}
        for p in (MM+'bms_glitchbunny_yone', IA+'bms_glitchbunny_yone', MM+'bms_personal_travel', '/plugins/BMSPersonalTravel'):
            preserved.update(snapshot_tree(p))
        (LOCAL/'protected-hashes.json').write_text(json.dumps(preserved, indent=2))
    if not (LOCAL/'before-generated.zip').exists():
        pack = download('/plugins/ItemsAdder/output/generated.zip').content
        (LOCAL/'before-generated.zip').write_bytes(pack)
    paths = [MM+ESS+'/Mobs/'+ESS+'_mobs.yml', MM+ESS+'/Skills/'+ESS+'_skills.yml', HUD, BRIDGE]
    original = {p: read(p) for p in paths}
    mobs = yaml.safe_load(original[paths[0]])
    kept_mobs = {k:v for k,v in mobs.items() if '_Portal_' in k}
    assert len(kept_mobs) == 8
    skills = yaml.safe_load(original[paths[1]])
    kept_skills = {'BMS_SAMUS_ESSENTIALS2_Object_Look': skills['BMS_SAMUS_ESSENTIALS2_Object_Look']}
    bridge = yaml.safe_load(original[BRIDGE])
    yone_bridge = {'BMS_WeaponHUD_BMS_Yone_Sword': bridge['BMS_WeaponHUD_BMS_Yone_Sword']}
    hud = yaml.safe_load(original[HUD])
    for layer in hud['bms_weapon_casting']['layers'].values():
        if 'conditions' in layer:
            layer['conditions'] = [c for c in layer['conditions'] if ' true texture ' not in c or '/icon_yone_' in c]
    retained = {
        paths[0]: yaml_bytes(kept_mobs), paths[1]: yaml_bytes(kept_skills),
        MM+ESS+'/packinfo.yml': yaml_bytes({'Name':'Personal travel visual dependencies','Version':'1.0'}),
    }
    asset_root = IA+ESS+'/resourcepack/assets/'+ESS
    for name in ('scroll_return', 'scroll_teleport'):
        for suffix in ('items/'+name+'.json', 'models/item/'+name+'.json', 'textures/item/'+name+'.png', 'textures/item/'+name+'_e.png'):
            p = asset_root+'/'+suffix
            retained[p] = read(p)
    blueprints = [n for n in listing(MODELS) if n.startswith('bms_samus_') and n.endswith('.bbmodel') and n[:-8] not in KEEP_MODELS]
    assert blueprints and all(n+'.bbmodel' in listing(MODELS) for n in KEEP_MODELS)
    icons = [n for n in listing(ICONS) if n.startswith('icon_') and not n.startswith('icon_yone_') and n != 'icon_cooldown.png']
    (LOCAL/'removal-plan.json').write_text(json.dumps({'backup':BACKUP,'blueprints':blueprints,'icons':icons,'retained':list(retained)},indent=2))
    print('Verified plan:',len(blueprints),'removed blueprints;',len(icons),'removed HUD icons;',len(retained),'retained files',flush=True)
    ensure('/bms_backups')
    ensure(BACKUP)
    for category, root, names in [('model-blueprints',MODELS,blueprints),('hud-icons',ICONS,icons)]:
        with ThreadPoolExecutor(max_workers=5) as pool:
            data = list(pool.map(read, [root+'/'+name for name in names]))
        buffer = BytesIO()
        with ZipFile(buffer, 'w', ZIP_DEFLATED) as archive:
            for name, contents in zip(names, data):
                archive.writestr(name, contents)
        archive_name = category+'.zip'
        (LOCAL/archive_name).write_bytes(buffer.getvalue())
        upload_new(BACKUP,{archive_name: buffer.getvalue()})
        assert download(BACKUP+'/'+archive_name).content == buffer.getvalue()
        print('Backed up',category,flush=True)
    for p,data in original.items():
        write(BACKUP+'/'+p.rsplit('/',1)[1],data)
    for root,label in [(MM,'mythic'),(IA,'itemsadder')]:
        for ns in ('bms_samus_rpg1','bms_samus_rpg2',ESS):
            move(root+ns,BACKUP+'/'+label+'-'+ns)
    directories = set()
    for p in retained:
        q=PurePosixPath(p).parent
        boundary=MM+ESS if p.startswith(MM) else IA+ESS
        directories.update(str(parent) for parent in (q,*q.parents) if str(parent).startswith(boundary))
    for p in sorted(directories,key=lambda p:len(PurePosixPath(p).parts)):
        ensure(p)
    for p,data in retained.items():
        write(p,data)
    assert all(read(p)==data for p,data in original.items() if p in (HUD,BRIDGE))
    write(HUD,yaml_bytes(hud))
    write(BRIDGE,yaml_bytes(yone_bridge))
    for root,names in ((MODELS,blueprints),(ICONS,icons)):
        assert all('/' not in n and n not in ('.','..') for n in names)
        call('POST','/files/delete',json={'root':root,'files':names})
    with ThreadPoolExecutor(max_workers=4) as pool:
        values=list(pool.map(read,preserved))
    assert all(hashlib.sha256(v).hexdigest()==preserved[p] for p,v in zip(preserved,values))
    assert not any(n.startswith(('bms_samus_rpg1','bms_samus_rpg2')) for n in listing(MODELS))
    assert not any(n in listing(MM) or n in listing(IA) for n in ('bms_samus_rpg1','bms_samus_rpg2'))
    print('Removal complete. Protected Yone/travel files match their snapshots. Backup:',BACKUP,flush=True)


if __name__ == '__main__':
    main()

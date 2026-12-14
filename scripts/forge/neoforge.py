"""Optional NeoForge / Create target. Share the Forge pipeline's verified vanilla, mappings and tools."""
from concurrent.futures import ThreadPoolExecutor
from io import BytesIO
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
import hashlib
import json
import os
import shutil
import subprocess
import sys

from toolchain import fetch

VERSION = '21.1.219'
INSTALLER = '140df0fa17fd438848051ecfa3d091081515ad12bfe34fa126405037ba01de44'
CREATE = 'ef87fe5709f1ba1f5b8bb20a2925b5afb4669e178fd6d8bf10c167759eefe37a'
CREATE_URL = 'https://cdn.modrinth.com/data/LNytGWDc/versions/UjX6dr61/create-1.21.1-6.0.10.jar'


# Pinned compile-only types and their Java supertypes. Neither Create nor Ponder
# is copied into the mod. Changing this list invalidates the remapped classpath.
CREATE_TYPES = (
    'api/contraption/BlockMovementChecks', 'content/equipment/wrench/IWrenchable',
    'content/kinetics/base/IRotate', 'content/kinetics/base/KineticBlockEntity',
    'content/kinetics/base/KineticBlock', 'content/kinetics/KineticNetwork', 'foundation/block/IBE',
    'content/kinetics/base/DirectionalShaftHalvesBlockEntity',
    'content/kinetics/transmission/SplitShaftBlockEntity', 'content/kinetics/gearbox/GearboxBlockEntity',
    'foundation/blockEntity/SmartBlockEntity', 'foundation/blockEntity/CachedRenderBBBlockEntity',
    'foundation/blockEntity/SyncedBlockEntity', 'foundation/utility/IInteractionChecker',
    'api/equipment/goggles/IHaveGoggleInformation', 'api/equipment/goggles/IHaveHoveringInformation',
    'api/equipment/goggles/IHaveCustomOverlayIcon', 'api/schematic/nbt/PartialSafeNBT',
    'api/schematic/requirement/SpecialBlockEntityItemRequirement',
)
PONDER_TYPE = 'net/createmod/ponder/api/VirtualBlockEntity.class'


def create_api(create, target):
    with ZipFile(create) as src, ZipFile(target, 'w') as api:
        for name in src.namelist():
            if name.endswith('.class') and name.removeprefix('com/simibubi/create/')[:-6].split('$')[0] in CREATE_TYPES:
                api.writestr(name, src.read(name))
        with ZipFile(BytesIO(src.read('META-INF/jarjar/ponder-neoforge-1.0.82+mc1.21.1.jar'))) as ponder:
            api.writestr(PONDER_TYPE, ponder.read(PONDER_TYPE))


def cp(paths):
    return os.pathsep.join(map(str, paths))


def remap(forge, *args):
    tools = cp((forge/'tool.cp').read_text().splitlines())
    subprocess.run(['java', '-Xmx1400m', '-cp', tools, 'ForgeRemap', args[0], Path(args[2]).parent/'neo.tiny', *args[1:]], check=True)


def prepare(forge, work, offline):
    work.mkdir(parents=True, exist_ok=True)
    installer, create = work/'installer.jar', work/'create.jar'
    url = f'https://maven.neoforged.net/releases/net/neoforged/neoforge/{VERSION}/neoforge-{VERSION}-installer.jar'
    fetch(installer, url, INSTALLER, offline)
    fetch(create, CREATE_URL, CREATE, offline)
    with ZipFile(installer) as jar:
        profile = json.loads(jar.read('install_profile.json'))
        runtime = json.loads(jar.read('version.json'))
        (work/'client.lzma').write_bytes(jar.read('data/client.lzma'))
    libraries = work/'libraries'
    artifacts = {i['name']: i['downloads']['artifact'] for i in profile['libraries'] + runtime['libraries']}
    files = {name: libraries/a['path'] for name, a in artifacts.items()}
    with ThreadPoolExecutor(6) as pool:
        futures = [pool.submit(fetch, files[n], a['url'], a['sha1'], offline, [forge/'libraries'/a['path']])
                   for n, a in artifacts.items()]
        for future in futures:
            future.result()
    vanilla = json.loads((forge/'toolchain/mojang_minecraft_info.json').read_bytes())
    classpath = [work/'game.jar', forge/'extras.jar', *sorted((forge/'toolchain').glob('annotations-*.jar'))]
    classpath += [files[a['name']] for a in runtime['libraries']]
    classpath += [forge/'libraries'/a['downloads']['artifact']['path'] for a in vanilla['libraries']
                  if 'natives-' not in a['downloads']['artifact']['path']]
    (work/'compile.cp').write_text('\n'.join(map(str, classpath)))
    stamp = work/'game.sha256'
    inputs = (INSTALLER, CREATE, (forge/'game.sha256').read_text(), *CREATE_TYPES, PONDER_TYPE)
    key = hashlib.sha256('\n'.join(inputs).encode()).hexdigest()
    if (work/'game.jar').exists() and stamp.is_file() and stamp.read_text() == key:
        return
    # Apply the pinned installer's client processors. Use local, hash-checked Mojang mappings.
    args = {k: work/(k+'.jar' if k in ('MC_SLIM','MC_EXTRA','MC_SRG','PATCHED') else k+'.txt')
            for k in profile['data']}
    args.update(MOJMAPS=forge/'client.txt', MINECRAFT_JAR=forge/'toolchain/minecraft-client.jar',
                BINPATCH=work/'client.lzma')
    with (work/'patch.log').open('w') as log:
        for step in profile['processors']:
            if 'client' not in step.get('sides', ['client']) or 'DOWNLOAD_MOJMAPS' in step['args']:
                continue
            tool = files[step['jar']]
            with ZipFile(tool) as jar:
                main = next(line.split(': ')[1] for line in jar.read('META-INF/MANIFEST.MF').decode().splitlines()
                            if line.startswith('Main-Class: '))
            deps = cp([tool, *(files[name] for name in step['classpath'])])
            params = [files[a[1:-1]] if a.startswith('[') else a.format(**args) for a in step['args']]
            subprocess.run(['java','-Xmx1200m','-cp',deps,main,*params], cwd=work, stdout=log,
                           stderr=subprocess.STDOUT, check=True)
    universal = files[f'net.neoforged:neoforge:{VERSION}:universal']
    with ZipFile(universal) as jar:
        rules = jar.read('META-INF/accesstransformer.cfg').decode() + '\n'
    rules += Path('src/main/resources/META-INF/accesstransformer.cfg').read_text()
    (work/'at.cfg').write_text(''.join(' '.join(l.split('#')[0].split())+'\n'
        for l in rules.splitlines() if l.split('#')[0].strip()))
    (work/'game.jar').unlink(missing_ok=True)
    # NeoForge adds overloads colliding with two Yarn aliases. Retain the original
    # Mojang names on both sides for these methods, including the production remap.
    lines = (forge/'dev.tiny').read_text().splitlines(keepends=True)
    with (work/'neo.tiny').open('w') as out:
        for line in lines:
            if line.startswith('c\t'):
                owner = line.split()[1]
            if line.startswith('\tm\t') and (owner, line.split()[2]) in {
                    ('net/minecraft/client/gui/Gui', 'renderItemHotbar'),
                    ('net/minecraft/world/entity/animal/horse/AbstractHorse', 'getBodyArmorAccess')}:
                continue
            out.write(line)
    create_api(create, work/'movement.jar')
    # NeoForge's patched archive contains changed classes only. Overlay on renamed vanilla.
    with ZipFile(args['PATCHED']) as patched, ZipFile(args['MC_SRG']) as base, ZipFile(work/'client.jar','w',ZIP_DEFLATED) as client:
        for name in sorted(set(patched.namelist()) | set(base.namelist())):
            if name.endswith('.class'):
                client.writestr(name, (patched if name in patched.NameToInfo else base).read(name))
    remap(forge, 'dev', work/'at.cfg', work/'game.jar', work/'client.jar', universal, work/'movement.jar')
    stamp.write_text(key)


def adapt(path, source):
    import neo_client
    for before, after in (
        ('net.minecraftforge.eventbus.api.', 'net.neoforged.bus.api.'),
        ('net.minecraftforge.api.distmarker.', 'net.neoforged.api.distmarker.'),
        ('net.minecraftforge.forgespi.', 'net.neoforged.neoforgespi.'),
        ('net.minecraftforge.fml.', 'net.neoforged.fml.'),
        ('net.minecraftforge.', 'net.neoforged.neoforge.'),
        ('MinecraftForge', 'NeoForge'),
    ):
        source = source.replace(before, after)
    if path.endswith('/UngravityForge.java'):
        source = source.replace('import net.neoforged.fml.javafmlmod.FMLJavaModLoadingContext;', '')
        source = source.replace('FMLJavaModLoadingContext context', 'IEventBus bus').replace(
            'var bus = context.getModEventBus();',
            '''bus.addListener(com.terminaldetector.drmd.forge.networking.v1.PayloadTypeRegistry::bind);
        if (net.neoforged.fml.ModList.get().isLoaded("create")) {
            bus.addListener(com.terminaldetector.drmd.forge.compat.CreateLoadCoupling::register);
            bus.addListener(com.terminaldetector.drmd.forge.compat.CreateLoadCoupling::creative);
            bus.addListener((net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent event) ->
                event.enqueueWork(com.terminaldetector.drmd.forge.compat.CreateIntegration::install));
        }''')
    elif path.endswith('/GravMaterial.java'):
        source = source.replace('ForgeEventFactory', 'EventHooks').replace('getMobGriefingEvent', 'canEntityGrief')
        source = source.replace('IForgeBlockState', 'IBlockStateExtension')
    elif path.endswith('/ServerEvents.java'):
        source = source.replace('event.TickEvent;', 'event.tick.ServerTickEvent;\nimport net.neoforged.neoforge.event.tick.LevelTickEvent;')
        source = source.replace('TickEvent.ServerTickEvent.', 'ServerTickEvent.').replace(
            'TickEvent.LevelTickEvent.', 'LevelTickEvent.').replace('e.level instanceof', 'e.getLevel() instanceof')
    elif path.endswith('/PlayerBlockBreakEvents.java'):
        source = source.replace('import net.neoforged.bus.api.Cancelable;', '').replace('@Cancelable', '')
        source = source.replace('state, player));', 'state, player)).isCanceled();')
    elif path.endswith('/ForgeTerrainData.java'):
        start = source.index('var manager = view.getModelDataManager();')
        end = source.index('return view.getExistingBlockEntity(pos)', start)
        source = source[:start] + '''if (!(view instanceof net.minecraft.server.world.ServerWorld world))
            return read(view.getModelData(pos));
        var chunk = world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return null;
        ''' + source[end:].replace('view.getExistingBlockEntity(pos)', 'chunk.getBlockEntity(pos)')
    elif path.endswith('/DrillRigOutput.java'):
        source = source.replace('common.capabilities.ForgeCapabilities', 'capabilities.Capabilities')
        source = source.replace('var owner = state.hasBlockEntity() ? world.getBlockEntity(outlet) : null;', '')
        source = source.replace('owner == null ? null : owner.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.DOWN).orElse(null)',
                                'world.getCapability(Capabilities.ItemHandler.BLOCK, outlet, Direction.DOWN)')
    return neo_client.transform(path, source)


def compile_mod(work, *, shaft_probe=False):
    main, overlay = Path('src/main/java'), Path('src/neoforge/java')
    generated, classes = work/'sources', work/'classes'
    for path in [generated, classes]:
        if path.exists():
            shutil.rmtree(path)
        path.mkdir()
    files = list(overlay.rglob('*.java'))
    # Dedicated, throwaway NeoForge test server only. Never add its world
    # fixture or event handler to the normal compiler or distribution.
    if shaft_probe:
        files.append(Path('src/neotest/java/com/terminaldetector/drmd/forge/compat/CreateShaftProbe.java'))
    for f in main.rglob('*.java'):
        rel = f.relative_to(main)
        if (overlay/rel).exists():
            continue
        data = f.read_text()
        changed = adapt(rel.as_posix(), data)
        if data != changed:
            f = generated/rel
            f.parent.mkdir(parents=True, exist_ok=True)
            f.write_text(changed)
        files.append(f)
    sources = work/'sources.txt'
    sources.write_text(''.join('"' + f.as_posix() + '"\n' for f in sorted(files)))
    subprocess.run(['javac', '-J-Xmx1450m', '--release', '21', '-encoding', 'UTF-8', '-proc:none', '-cp',
                    cp((work/'compile.cp').read_text().splitlines()), '-d', classes, '@'+str(sources)], check=True)


def resource_bytes(name, data):
    # NeoForge 21.1 rejects the Forge face metadata key, even on inherited
    # models. Preserve the light values and the original Forge resources.
    if name.startswith('assets/') and '/models/' in name and name.endswith('.json') and b'"forge_data"' in data:
        model = json.loads(data)
        for element in model.get('elements', []):
            for node in (element, *element.get('faces', {}).values()):
                if 'forge_data' in node:
                    if 'neoforge_data' in node:
                        raise ValueError(f'Conflicting face metadata in {name}')
                    node['neoforge_data'] = node.pop('forge_data')
        return json.dumps(model, indent=2).encode() + b'\n'
    return data


def package(forge, work, resources, target, version):
    if (work/'classes/com/terminaldetector/drmd/forge/compat/CreateShaftProbe.class').exists():
        raise ValueError('Recompile without the dedicated server test fixture before packaging')
    prod = work/'neoforge-mojmap.jar'
    prod.unlink(missing_ok=True)
    remap(forge, 'prod', work/'game.jar', prod, work/'classes')
    target.parent.mkdir(exist_ok=True, parents=True)
    # NeoForge supplies MixinExtras and reads [[mixins]] from neoforge.mods.toml.
    with ZipFile(prod) as src, ZipFile(work/'release.jar', 'w', ZIP_DEFLATED) as jar:
        jar.writestr('META-INF/MANIFEST.MF', 'Manifest-Version: 1.0\r\nImplementation-Version: '+version+'\r\n\r\n')
        jar.write('LICENSE', 'META-INF/LICENSE-drmd')
        for name in sorted(src.namelist()):
            if not name.endswith('.class'):
                continue
            data = src.read(name)
            if any(x in data for x in (b'net/minecraftforge/', b'net/fabricmc/', b'net/minecraft/class_')):
                raise ValueError('Wrong loader or mappings in '+name)
            jar.writestr(name, data)
        for root in (resources, Path('src/neoforge/resources')):
            for path in sorted(root.rglob('*')):
                if path.is_file() and path.name != 'mods.toml':
                    name = path.relative_to(root).as_posix()
                    jar.writestr(name, resource_bytes(name, path.read_bytes()))
        for name in ['META-INF/neoforge.mods.toml', 'drmd.mixins.json', 'META-INF/accesstransformer.cfg',
                     'assets/drmd/blockstates/create_load_coupling.json',
                     'assets/drmd/models/item/create_load_coupling.json',
                     'assets/drmd/models/block/create_load_coupling.json',
                     'data/drmd/recipe/create/create_load_coupling.json',
                     'data/drmd/loot_table/blocks/create_load_coupling.json']:
            jar.getinfo(name)
    shutil.copyfile(work/'release.jar', target)
    print(target, hashlib.sha256(target.read_bytes()).hexdigest())


if __name__ == '__main__':
    forge, work, resources, target = map(lambda arg: Path(arg).resolve(), sys.argv[1:5])
    prepare(forge, work, sys.argv[6].lower() == 'true')
    compile_mod(work)
    package(forge, work, resources, target, sys.argv[5])

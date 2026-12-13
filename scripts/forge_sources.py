"""Generate the Forge source set without modifying the shared or Fabric source trees."""
from pathlib import Path
import re
import sys
from forge_models import transform as models
from forge_registries import transform as registries

FORGE = 'com.terminaldetector.drmd.forge.'


def transform(path, text):
    text = registries(path, models(path, text))
    text = text.replace('net.fabricmc.fabric.api.', FORGE).replace('net.fabricmc.loader.api.', FORGE + 'loader.')
    text = text.replace('FabricLoader', 'PlatformLoader')
    if path.endswith(('/DescentMod.java', '/DescentClient.java')):
        text = re.sub(r'import net.fabricmc.api.(?:Client)?ModInitializer;\n', '', text)
        text = re.sub(r' implements (?:Client)?ModInitializer', '', text)
        text = re.sub(r'@Override\s+(public void onInitialize)', r'\1', text)
        text = re.sub(r'(net.minecraft.client.gui.screen.ingame.HandledScreens\.register\([^;]+\));',
                      FORGE + r'client.ForgeClient.registerScreens(() -> \1);', text)
    if path.endswith("/LocalGravityOverlayMixin.java"):
        # Forge moves the eight samples to the common overlay lookup.
        text = text.replace('method="getInWallBlockState"', 'method="getOverlayBlock"')
    if path.endswith(('/DiagStartup.java', '/DiagnosticsExport.java')):
        text = text.replace('"fabricloader"', '"forge"').replace(', "fabric-api"', '')
        text = text.replace('getMetadata().getVersion().getFriendlyString()', 'version()')
        text = text.replace('access widener', 'access transformer').replace('ACCESS WIDENER', 'ACCESS TRANSFORMER')
        text = text.replace('drmd.accesswidener', 'META-INF/accesstransformer.cfg')
    if 'net.fabricmc.' in text:
        raise ValueError('Unported Fabric dependency in ' + path)
    return text


def prepare(target):
    main, forge = Path('src/main/java'), Path('src/forge/java')
    for source in main.rglob('*.java'):
        path = source.relative_to(main)
        if (forge/path).is_file() or path.name == 'CubicStackPreLaunch.java':
            continue
        dest = target/path
        dest.parent.mkdir(exist_ok=True, parents=True)
        dest.write_text(transform(path.as_posix(), source.read_text(encoding='utf-8')), encoding='utf-8')


if __name__ == '__main__':
    prepare(Path(sys.argv[1]))

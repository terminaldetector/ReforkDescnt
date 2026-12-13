"""Use Forge's registry phases without duplicating the shared content definitions."""
import re


def transform(path, text):
    if not re.search(r'\bRegistry\.register\(', text):
        return text
    path = str(path)
    text = re.sub(r'\bRegistry\.register\(', 'ForgeRegistries.register(', text)
    text = re.sub(r'(?m)^package [^;]+;', r'\g<0>\n\nimport com.terminaldetector.drmd.forge.registry.ForgeRegistries;', text, count=1)
    text = re.sub(r'(?m)^import [\w.]+\.(?:FabricItemGroup|ItemGroupEvents|FabricDefaultAttributeRegistry);\n', '', text)
    text = re.sub(r'FabricDefaultAttributeRegistry\.register\(([^,]+),', r'ForgeRegistries.attributes(\1, () -> ', text)
    text = text.replace('FabricItemGroup.builder()', 'ItemGroup.builder()')
    text = re.sub(r'ItemGroupEvents\.modifyEntriesEvent\(([\w.]+)\)\.register\(', r'ForgeRegistries.contents(\1, ', text)
    if path.endswith('/entity/ModEntities.java'):
        # Fabric supplies a no-arg builder extension. Forge uses the complete entity id.
        text = re.sub(r'ForgeRegistries\.register\(\s*Registries\.ENTITY_TYPE,', 'ForgeRegistries.entity(Registries.ENTITY_TYPE,', text)
        text = re.sub(r'\.build\(\)(?=\s*\);)', '', text)
    if path.endswith('/entity/ModBlockEntities.java'):
        # No vanilla data-fixer schema is defined for these block entities.
        text = text.replace('.build()', '.build(null)')
    return text

"""Adapt the small client API differences after the common package migration.

Edit the shared implementation in src/main. Keep the exact signature checks so
an upstream change cannot silently leave a Forge callback on the wrong bus.
"""


def transform(path, source):
    def edit(old, new, count=1):
        nonlocal source
        if source.count(old) != count:
            raise ValueError(f'NeoForge client API changed in {path}: expected {count} x {old!r}')
        source = source.replace(old, new)

    if path.endswith('/ForgeClient.java'):
        edit('import net.neoforged.neoforge.event.TickEvent;',
             'import net.neoforged.neoforge.client.event.ClientTickEvent;')
        edit('TickEvent.ClientTickEvent.', 'ClientTickEvent.', 2)
        edit('registerScreens(Runnable registration) {\n        enqueueSetup(registration);',
             'registerScreens(Consumer<net.neoforged.neoforge.client.event.RegisterMenuScreensEvent> registration) {\n'
             '        onModEvent(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent.class, registration);')

    elif path.endswith('/DescentClient.java'):
        # MenuScreens.register is private on NeoForge.
        edit('ForgeClient.registerScreens(() -> net.minecraft.client.gui.screen.ingame.HandledScreens.register(',
             'ForgeClient.registerScreens(event -> event.register(')

    elif path.endswith('/HudRenderCallback.java'):
        edit('AddGuiOverlayLayersEvent', 'RegisterGuiLayersEvent', 2)
        edit('gui.overlay.ForgeLayeredDraw', 'gui.VanillaGuiLayers')
        edit('event.getLayeredDraw().add(ForgeLayeredDraw.POST_SLEEP_STACK,',
             'event.registerAbove(VanillaGuiLayers.SLEEP_OVERLAY,')
        edit('(draw, ticks) -> {', '(draw, ticks) -> {\n'
             '                    if (net.minecraft.client.MinecraftClient.getInstance().options.hudHidden) return;')

    elif path.endswith('/CarvedWaterRendering.java'):
        edit('client.ForgeHooksClient;', 'client.textures.FluidSpriteCache;')
        edit('ForgeHooksClient.getFluidSprites', 'FluidSpriteCache.getFluidSprites')

    elif path.endswith('/MissileItemModels.java'):
        # NeoForge has a single RenderTypeGroup constructor argument.
        edit('RenderTypeGroup.EMPTY, RenderTypeGroup.EMPTY', 'RenderTypeGroup.EMPTY')

    elif path.endswith('/HybridTerrainModel.java'):
        # Keep the delegate's default lighting policy for third party models.
        edit('import net.neoforged.neoforge.client.ChunkRenderTypeSet;',
             'import net.neoforged.neoforge.client.ChunkRenderTypeSet;\n'
             'import net.neoforged.neoforge.common.util.TriState;')
        edit('boolean useAmbientOcclusion(BlockState state, RenderLayer layer)',
             'TriState useAmbientOcclusion(BlockState state, ModelData data, RenderLayer layer)')
        edit('return false;\n        return super.useAmbientOcclusion(state, layer);',
             'return TriState.FALSE;\n        return super.useAmbientOcclusion(state, data, layer);')

    return source

"""Port the two Fabric render-attachment calls to Forge model data."""


def _once(text, old, new):
    if text.count(old) != 1:
        raise ValueError("Unexpected carved terrain source: " + old)
    return text.replace(old, new)


def transform(path, text):
    if str(path).endswith("/world/geometry/HybridTerrain.java"):
        return _once(text, "world.getBlockEntityRenderData(p)", "ForgeTerrainData.at(world, p)")
    if not str(path).endswith("/world/micro/CarvedBlockEntity.java"):
        return text
    text = _once(text, "import net.minecraft.block.BlockState;", """import net.minecraft.block.BlockState;
import com.terminaldetector.drmd.world.geometry.ForgeTerrainData;
import net.minecraftforge.client.model.data.ModelData;""")
    text = _once(text, "\t@Override\n\tpublic com.terminaldetector.drmd.world.geometry.HybridTerrain.Data getRenderData()", """
    private volatile ModelData modelData = ForgeTerrainData.pack(getRenderData());

    @Override
    public ModelData getModelData() { return modelData; }

    private void refreshGeometry() {
        modelData = ForgeTerrainData.pack(getRenderData());
        requestModelDataUpdate();
    }

    public com.terminaldetector.drmd.world.geometry.HybridTerrain.Data getRenderData()""")
    text = _once(text, "private void sync() {", "private void sync() {\n\t\trefreshGeometry();")
    return _once(text, "// BE packets change geometry", "refreshGeometry();\n\t\t// BE packets change geometry")

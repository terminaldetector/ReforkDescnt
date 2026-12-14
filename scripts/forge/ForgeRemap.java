import net.fabricmc.tinyremapper.*;
import net.fabricmc.tinyremapper.extension.mixin.MixinExtension;
import net.minecraftforge.srgutils.IMappingFile;
import org.objectweb.asm.*;
import java.nio.file.*;
import java.util.*;

/** Build-time only. Compile shared code in Yarn against the actual patched game, then emit Mojmap. */
public final class ForgeRemap {
    public static void main(String[] args) throws Exception {
        if ("maps".equals(args[0])) {
            IMappingFile.load(Path.of(args[1]).toFile()).write(Path.of(args[2]).toAbsolutePath(), args[2].endsWith(".tsrg") ? IMappingFile.Format.TSRG : IMappingFile.Format.TSRG2, false);
            return;
        }
        boolean dev = "dev".equals(args[0]);
        var builder = TinyRemapper.newRemapper().threads(2)
                .withMappings(TinyUtils.createTinyMappingProvider(Path.of(args[1]), dev ? "moj" : "named", dev ? "named" : "moj"));
        if (dev) {
            var access = new HashMap<String,String>();
            for (String line : Files.readAllLines(Path.of(args[2]))) {
                var cols = line.split(" ");
                access.put(cols[1].replace('.', '/') + (cols.length > 2 ? " " + cols[2] : ""), cols[0]);
            }
            builder.extraPreApplyVisitor((cls, output) -> new ClassVisitor(Opcodes.ASM9, output) {
                int adjust(int flags, String name) {
                    String rule = access.get(name);
                    if (rule == null) return flags;
                    if (rule.endsWith("-f")) flags &= ~Opcodes.ACC_FINAL;
                    if (rule.startsWith("public")) flags = (flags & ~7) | Opcodes.ACC_PUBLIC;
                    if (rule.startsWith("protected") && (flags & Opcodes.ACC_PUBLIC) == 0) flags = (flags & ~7) | Opcodes.ACC_PROTECTED;
                    return flags;
                }
                public void visit(int v,int a,String n,String s,String p,String[] i) {
                    super.visit(v,adjust(a,n),n,s,p,i);
                }
                public void visitInnerClass(String n,String o,String i,int a) {
                    super.visitInnerClass(n,o,i,adjust(a,n));
                }
                public FieldVisitor visitField(int a,String n,String d,String s,Object val) {
                    return super.visitField(adjust(a,cls.getName()+" "+n),n,d,s,val);
                }
                public MethodVisitor visitMethod(int a,String n,String d,String s,String[] e) {
                    return super.visitMethod(adjust(a,cls.getName()+" "+n+d),n,d,s,e);
                }
            });
        } else builder.extension(new MixinExtension());
        var tr = builder.build();
        try (var sink = new OutputConsumerPath.Builder(Path.of(args[3])).build()) {
            if (!dev) {
                // A classpath entry may be a symlink to the extracted Create API.
                // TinyRemapper walks directory roots without following symlinks. A
                // missing KineticBlock parent leaves inherited methods in Yarn.
                for (String root : args[2].split(java.util.regex.Pattern.quote(java.io.File.pathSeparator)))
                    tr.readClassPath(Path.of(root).toRealPath());
            }
            for(int i=4;i<args.length;i++) tr.readInputs(Path.of(args[i]));
            tr.apply(sink);
        } finally { tr.finish(); }
    }
}

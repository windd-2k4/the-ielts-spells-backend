import java.nio.file.Files;
import java.nio.file.Path;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/** Replaces only storeR2 in the deployed class, retaining production-only methods. */
public final class PatchProductionR2StoreMethod {
    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("production.class patch.class output.class");
        ClassNode deployed = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(args[0]))).accept(deployed, 0);
        ClassNode compiled = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(args[1]))).accept(compiled, 0);
        if (!deployed.name.equals(compiled.name)) throw new IllegalStateException("Class name mismatch");
        MethodNode replacement = compiled.methods.stream()
                .filter(method -> method.name.equals("storeR2"))
                .findFirst().orElseThrow();
        int replaced = 0;
        for (int i = 0; i < deployed.methods.size(); i++) {
            MethodNode method = deployed.methods.get(i);
            if (method.name.equals(replacement.name) && method.desc.equals(replacement.desc)) {
                deployed.methods.set(i, replacement);
                replaced++;
            }
        }
        if (replaced != 1) throw new IllegalStateException("Expected exactly one storeR2 method, found " + replaced);
        ClassWriter writer = new ClassWriter(0);
        deployed.accept(writer);
        Files.write(Path.of(args[2]), writer.toByteArray());
    }
}

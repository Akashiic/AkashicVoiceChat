import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

/**
 * Runs a QA program against LWJGL 3, the way the modpack does. lwjgl3ify rewrites every class of a mod when it loads,
 * from {@code org.lwjgl} (LWJGL 2) to its own {@code org.lwjglx}; this launcher applies the same rule, so a program
 * exercises the wrappers and the OpenAL Soft library that players have.
 *
 * <p>
 * Usage: {@code java -cp <ASM 9 and this class> Lwjgl3Launcher <class path> <main class> [arguments]}
 */
public final class Lwjgl3Launcher extends URLClassLoader {

    private static final Remapper LWJGL_3 = new Remapper() {

        @Override
        public String map(String internalName) {
            return internalName.startsWith("org/lwjgl/") ? "org/lwjglx/" + internalName.substring("org/lwjgl/".length())
                : internalName;
        }
    };

    static {
        registerAsParallelCapable();
    }

    private Lwjgl3Launcher(URL[] classPath) {
        super("lwjgl3", classPath, ClassLoader.getPlatformClassLoader());
    }

    public static void main(String[] args) throws Throwable {
        var urls = new ArrayList<URL>();
        for (String entry : args[0].split(System.getProperty("path.separator"))) {
            urls.add(
                Path.of(entry)
                    .toUri()
                    .toURL());
        }
        var loader = new Lwjgl3Launcher(urls.toArray(URL[]::new));
        Thread.currentThread()
            .setContextClassLoader(loader);
        var main = loader.loadClass(args[1])
            .getMethod("main", String[].class);
        main.setAccessible(true);
        try {
            main.invoke(null, (Object) Arrays.copyOfRange(args, 2, args.length));
        } catch (InvocationTargetException wrapped) {
            throw wrapped.getCause();
        }
    }

    /** The real one starts the window system of the game, which sound does not need. */
    private Class<?> defineSys() {
        var writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "org/lwjglx/Sys", null, "java/lang/Object", null);
        var initialize = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "initialize", "()V", null, null);
        initialize.visitCode();
        initialize.visitInsn(Opcodes.RETURN);
        initialize.visitMaxs(0, 0);
        initialize.visitEnd();
        byte[] bytes = writer.toByteArray();
        return defineClass("org.lwjglx.Sys", bytes, 0, bytes.length);
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        if (name.equals("org.lwjglx.Sys")) return defineSys();
        if (name.startsWith("org.lwjgl") || name.startsWith("me.eigenraven.")
            || name.startsWith("com.gtnewhorizons.")) return super.findClass(name);
        try (InputStream input = getResourceAsStream(name.replace('.', '/') + ".class")) {
            if (input == null) throw new ClassNotFoundException(name);
            var writer = new ClassWriter(0);
            new ClassReader(input).accept(new ClassRemapper(writer, LWJGL_3), 0);
            byte[] bytes = writer.toByteArray();
            return defineClass(name, bytes, 0, bytes.length);
        } catch (IOException failure) {
            throw new ClassNotFoundException(name, failure);
        }
    }
}

package copper.standalone;

import copper.loader.*;
import copper.loader.container.*;
import copper.loader.container.resource.*;
import copper.loader.util.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;

/**
 * Standard standalone desktop host implementation of {@link IPlatform}.
 *
 * <p>Provides jar/folder-backed containers, core-mod extraction, and native library extraction.</p>
 */
public class Platform implements IPlatform {
    /** Path to the game jar files. */
    public static List<File> gameJars = new ArrayList<>();
    /** Game data directory (default: {@code .mindustry}). */
    public static File gameData;

    /** Opens a directory or jar/zip file as an {@link IResource}. */
    static IResource openResource(File file) throws IOException {
        return file.isDirectory() ? new FolderResource(file) : new ZipResource(new ZipFile(file));
    }

    @Override
    public String extractLibrary(byte[] library, String name) {
        try {
            File target = new File(Loader.vars.loaderDataFolder, "lib/" + System.mapLibraryName(name));
            extractFile(library, target);
            return target.getAbsolutePath();
        } catch (Throwable e) {
            Log.error("Failed to extract library: " + name);
            Log.error(e);
            return null;
        }
    }

    @Override
    public void extractCoreMod() {
        File target = new File(Loader.vars.copperModFolder, "copper-core.jar");
        byte[] data = Loader.container.resource.get("core-mod.jar");
        if (data == null)
            throw new RuntimeException("no core mod found in package");
        extractFile(data, target);
    }

    @Override
    public MixinContainer createModContainer(File file) {
        return createJarContainer(List.of(file));
    }

    @Override
    public MixinContainer createGameContainer() {
        return createJarContainer(gameJars);
    }

    @Override
    public Container createLoaderContainer() {
        return new DelegatedContainer(Loader.class.getClassLoader());
    }

    @Override
    public File getGameDataFolder() {
        return gameData;
    }

    /** Creates a {@link MixinContainer} backed by zip/jar files or directories. */
    private MixinContainer createJarContainer(List<File> files) {
        try {
            MixinContainer container = new MixinContainer();
            for (var file : files)
                container.resource.resources.add(openResource(file));
            return container;
        } catch (Throwable e) {
            throw new RuntimeException("failed to create container", e);
        }
    }

    /**
     * Extracts a byte array to a file, but only if the file doesn't
     * already exist with the same content.
     */
    private void extractFile(byte[] data, File file) {
        try (var fis = new FileInputStream(file)) {
            byte[] curr = Streams.readAllBytes(fis);
            if (Arrays.equals(data, curr))
                return;
        } catch (Throwable ignored) {}

        try {
            file.getParentFile().mkdirs();
            try (var fos = new FileOutputStream(file, false)) {
                fos.write(data);
            }
        } catch (Throwable e) {
            throw new RuntimeException("failed to extract file", e);
        }
    }
}

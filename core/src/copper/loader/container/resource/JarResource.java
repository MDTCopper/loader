package copper.loader.container.resource;

import java.io.*;
import java.util.jar.*;
import java.util.zip.*;

/**
 * Reads resources from a jar file with Multi-Release JAR support for the running JVM version.
 */
public class JarResource extends ZipResource {
    /** The opened jar file. */
    public JarFile jar;

    /**
     * Opens {@code file} as a Multi-Release aware {@link JarFile} for {@link Runtime#version()}.
     *
     * @param file the jar file to open
     */
    public JarResource(File file) throws IOException {
        this(new JarFile(file, false, ZipFile.OPEN_READ, Runtime.version()));
    }

    /**
     * @param jar the jar file to read from
     */
    public JarResource(JarFile jar) {
        super(jar);
        this.jar = jar;
    }
}

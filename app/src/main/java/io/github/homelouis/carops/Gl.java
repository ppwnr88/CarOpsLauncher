package io.github.homelouis.carops;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES30;
import android.opengl.GLUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/** Shader programs and pictures for the moving backgrounds. Everything here belongs to one GL context and its thread. */
final class Gl {
    static final int CLAMP = GLES30.GL_CLAMP_TO_EDGE, REPEAT = GLES30.GL_REPEAT, MIRROR = GLES30.GL_MIRRORED_REPEAT;
    private static final int ANISOTROPY = 0x84FE;

    static final class Picture {
        final int id;
        final float aspect; // Width over height.
        Picture(int id, float aspect) { this.id = id; this.aspect = aspect; }
    }

    static final class Program {
        final int id;
        private final Map<String, Integer> at = new HashMap<>();
        Program(int id) { this.id = id; }
        int at(String name) { return at.computeIfAbsent(name, n -> GLES30.glGetUniformLocation(id, n)); }
    }

    private final AssetManager assets;
    private final ExecutorService worker;
    private final Consumer<Runnable> onGl;
    private final Map<String, Picture> pictures = new HashMap<>();
    private final Set<String> loading = new HashSet<>(), missing = new HashSet<>();
    private final boolean small; // For units with little memory: car sheets at half size, a quarter of the memory.
    private boolean dead;

    Gl(AssetManager assets, ExecutorService worker, Consumer<Runnable> onGl, boolean small) {
        this.small = small;
        this.assets = assets;
        this.worker = worker;
        this.onGl = onGl;
        ByteBuffer corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder());
        corners.asFloatBuffer().put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1});
        int[] b = new int[1];
        GLES30.glGenBuffers(1, b, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, b[0]);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 32, corners, GLES30.GL_STATIC_DRAW);
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0);
    }

    /** The context is gone, so pictures still being read must not be sent to the next one. */
    void drop() { dead = true; }

    boolean idle() { return loading.isEmpty(); }

    Program program(String vertex, String fragmentFile) throws IOException {
        int p = GLES30.glCreateProgram();
        GLES30.glAttachShader(p, shader(GLES30.GL_VERTEX_SHADER, vertex));
        GLES30.glAttachShader(p, shader(GLES30.GL_FRAGMENT_SHADER, read(fragmentFile)));
        GLES30.glBindAttribLocation(p, 0, "p");
        GLES30.glLinkProgram(p);
        int[] ok = new int[1];
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new IOException(fragmentFile + ": " + GLES30.glGetProgramInfoLog(p));
        return new Program(p);
    }

    private static int shader(int type, String source) throws IOException {
        int s = GLES30.glCreateShader(type);
        GLES30.glShaderSource(s, source);
        GLES30.glCompileShader(s);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new IOException(GLES30.glGetShaderInfoLog(s));
        return s;
    }

    private String read(String file) throws IOException {
        try (InputStream in = assets.open("scene/" + file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            return out.toString("UTF-8");
        }
    }

    /** The picture, or null while it is still being read. */
    Picture picture(String file, int wrapX, int wrapY) {
        Picture p = pictures.get(file);
        if (p != null || missing.contains(file) || !loading.add(file)) return p;
        try {
            worker.execute(() -> {
                Bitmap read = decode(file);
                onGl.accept(() -> {
                    if (dead) { if (read != null) read.recycle(); return; }
                    loading.remove(file);
                    if (read == null) { missing.add(file); return; }
                    pictures.put(file, upload(read, wrapX, wrapY));
                    read.recycle();
                });
            });
        } catch (RejectedExecutionException e) { loading.remove(file); }
        return null;
    }

    /** A name such as "civic-#1D4F9E.webp" is a car in the driver's own colour. */
    private Bitmap decode(String file) {
        int own = file.indexOf('#');
        try {
            if (own < 0) return decode(file, false);
            String car = file.substring(0, own);
            Bitmap white = decode(car + "white.webp", true), black = decode(car + "black.webp", false);
            CarPaint.mix(white, black, CarPaint.rgb(file.substring(own, own + 7)));
            black.recycle();
            return white;
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            android.util.Log.w("CarOps", "picture " + file, e);
            return own < 0 ? null : decode(file.substring(0, own) + "grey.webp"); // Too little memory for two sheets: better a grey car than none.
        }
    }

    private Bitmap decode(String file, boolean mutable) throws IOException {
        try (InputStream in = assets.open("scene/" + file)) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPremultiplied = false; // The shaders multiply by alpha themselves.
            o.inMutable = mutable;
            String car = file.substring(0, Math.max(0, file.indexOf('-')));
            if (small && (file.startsWith("xpander_") || LiveView.CARS.contains(car))) o.inSampleSize = 2;
            return BitmapFactory.decodeStream(in, null, o);
        }
    }

    static Picture upload(Bitmap b, int wrapX, int wrapY) {
        int[] t = new int[1];
        GLES30.glGenTextures(1, t, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t[0]);
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, b, 0);
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrapX);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrapY);
        if (wrapY == REPEAT && String.valueOf(GLES30.glGetString(GLES30.GL_EXTENSIONS)).contains("texture_filter_anisotropic")) {
            GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, ANISOTROPY, 8);
        }
        return new Picture(t[0], b.getWidth() / (float) b.getHeight());
    }

    /** Frees pictures with this prefix that are no longer wanted: a car sheet alone takes 40 MB. */
    void keepOnly(String prefix, Set<String> wanted) {
        for (Iterator<Map.Entry<String, Picture>> i = pictures.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<String, Picture> e = i.next();
            if (!e.getKey().startsWith(prefix) || wanted.contains(e.getKey())) continue;
            GLES30.glDeleteTextures(1, new int[]{e.getValue().id}, 0);
            i.remove();
        }
    }

    static void bind(int unit, Picture p) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, p == null ? 0 : p.id);
    }
}

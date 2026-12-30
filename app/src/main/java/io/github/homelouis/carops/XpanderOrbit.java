package io.github.homelouis.carops;

import android.content.Context;
import android.graphics.Color;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import android.util.Log;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.GZIPInputStream;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.opengles.GL10;

/** External 3D model with an orbit camera. Opens only while the model viewer is on screen. */
final class XpanderOrbit extends GLSurfaceView implements GLSurfaceView.Renderer {
    private static final int STRIDE = 11 * Float.BYTES;
    private static final String VERTEX = "attribute vec3 point, normal; attribute vec4 surface; attribute float lamp;"
            + "uniform mat4 mvp; varying vec3 p,n; varying vec4 s; varying float e;"
            + "void main(){p=point;n=normal;s=surface;e=lamp;gl_Position=mvp*vec4(point,1.);}";
    private static final String FRAGMENT = "precision highp float; varying vec3 p,n; varying vec4 s; varying float e;"
            + "uniform vec3 eye;"
            + "void main(){vec3 N=normalize(n); if(!gl_FrontFacing)N=-N;"
            + "vec3 V=normalize(eye-p),L=normalize(vec3(-.5,.5,.88)),F=normalize(vec3(.45,-.65,.48));"
            + "float light=.35+.67*max(0.,dot(N,L))+.40*max(0.,dot(N,F));"
            + "float spec=pow(max(0.,dot(N,normalize(V+L))),24.)*(.11+.32*s.a);"
            + "float rim=pow(1.-max(dot(N,V),0.),3.)*(.03+.12*s.a);"
            + "vec3 rgb=s.rgb*(light+e)+vec3(.77,.87,1.)*(spec+rim);"
            + "gl_FragColor=vec4(pow(clamp(rgb,0.,1.),vec3(.4545)),1.);}";
    private final Xpander model;
    private final int background;
    private final Runnable failed;
    private final ScaleGestureDetector pinch;
    private final float[] view = new float[16], projection = new float[16], transform = new float[16];
    private volatile float yaw = 31, pitch = 18, zoom = 1;
    private float downX, downY, aspect = 1;
    private boolean dragged, scaling;
    private int program, buffer, count, mvp, eye;

    XpanderOrbit(Context context, Xpander model, int background, Runnable failed) {
        super(context);
        this.model = model;
        this.background = background;
        this.failed = failed;
        setEGLContextClientVersion(2);
        setEGLConfigChooser(XpanderOrbit::chooseConfig);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
        setContentDescription(Lang.t("โมเดลรถสามมิติ ลากเพื่อหมุน", "3D car model. Drag to rotate"));
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                zoom = Math.max(.72f, Math.min(1.65f, zoom * detector.getScaleFactor()));
                scaling = true;
                requestRender();
                return true;
            }
        });
    }

    private static EGLConfig chooseConfig(EGL10 egl, EGLDisplay display) {
        EGLConfig[] configs = new EGLConfig[1];
        int[] count = new int[1];
        for (int samples : new int[]{4, 0}) {
            int[] attributes = {EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_ALPHA_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, 4,
                    EGL10.EGL_SAMPLE_BUFFERS, samples > 0 ? 1 : 0, EGL10.EGL_SAMPLES, samples, EGL10.EGL_NONE};
            if (egl.eglChooseConfig(display, attributes, configs, configs.length, count) && count[0] > 0) return configs[0];
        }
        throw new IllegalArgumentException("No OpenGL window configuration for the 3D viewer");
    }

    void angle(float yaw, float pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
        zoom = 1;
        requestRender();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        pinch.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                dragged = scaling = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!scaling && event.getPointerCount() == 1) {
                    float x = event.getX(), y = event.getY();
                    if (Math.abs(x - downX) + Math.abs(y - downY) > 2 || dragged) {
                        yaw = (yaw + (x - downX) * .42f) % 360;
                        pitch = Math.max(-84, Math.min(87, pitch + (y - downY) * .31f));
                        downX = x;
                        downY = y;
                        dragged = true;
                        requestRender();
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragged && !scaling) performClick();
                return true;
            default: return true;
        }
    }

    @Override public boolean performClick() { return super.performClick(); }

    @Override public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        program = buffer = count = 0;
        try {
            program = GLES20.glCreateProgram();
            installShader(GLES20.GL_VERTEX_SHADER, VERTEX);
            installShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT);
            GLES20.glBindAttribLocation(program, 0, "point");
            GLES20.glBindAttribLocation(program, 1, "normal");
            GLES20.glBindAttribLocation(program, 2, "surface");
            GLES20.glBindAttribLocation(program, 3, "lamp");
            GLES20.glLinkProgram(program);
            int[] result = new int[1];
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, result, 0);
            if (result[0] == 0) throw new IOException(GLES20.glGetProgramInfoLog(program));
            mvp = GLES20.glGetUniformLocation(program, "mvp");
            eye = GLES20.glGetUniformLocation(program, "eye");
            loadMesh();
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        } catch (IOException | RuntimeException e) {
            Log.w("CarOps", "3D model " + model.art, e);
            post(failed);
        }
    }

    private void installShader(int type, String source) throws IOException {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            String error = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new IOException(error);
        }
        GLES20.glAttachShader(program, shader);
        GLES20.glDeleteShader(shader);
    }

    private void loadMesh() throws IOException {
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(getContext().getAssets().open(model.meshFile())))) {
            if (in.readInt() != 0x58504431) throw new IOException("Unknown car model format");
            int vertices = Integer.reverseBytes(in.readInt());
            if (vertices < 3 || vertices > 180_000 || vertices % 3 != 0) throw new IOException("Invalid car geometry");
            int remaining = vertices * STRIDE;
            ByteBuffer data = ByteBuffer.allocateDirect(remaining).order(ByteOrder.nativeOrder());
            byte[] chunk = new byte[8192];
            while (remaining > 0) {
                int bytes = Math.min(chunk.length, remaining);
                in.readFully(chunk, 0, bytes);
                data.put(chunk, 0, bytes);
                remaining -= bytes;
            }
            data.position(0);
            int[] id = new int[1];
            GLES20.glGenBuffers(1, id, 0);
            buffer = id[0];
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer);
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vertices * STRIDE, data, GLES20.GL_STATIC_DRAW);
            count = vertices;
        }
    }

    @Override public void onSurfaceChanged(GL10 unused, int width, int height) {
        GLES20.glViewport(0, 0, width, height);
        aspect = Math.max(1, width) / (float) Math.max(1, height);
    }

    @Override public void onDrawFrame(GL10 unused) {
        GLES20.glClearColor(Color.red(background) / 255f, Color.green(background) / 255f, Color.blue(background) / 255f, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        if (count == 0) return;

        float a = (float) Math.toRadians(yaw), b = (float) Math.toRadians(pitch);
        float orbit = 9 * (float) Math.cos(b);
        float x = (float) Math.sin(a) * orbit, y = (float) Math.cos(a) * orbit, z = .86f + 9 * (float) Math.sin(b);
        Matrix.setLookAtM(view, 0, x, y, z, 0, 0, .86f, 0, 0, 1);
        float h = Math.max(1.11f + 1.38f * Math.abs((float) Math.sin(b)), 2.65f / aspect) / zoom;
        Matrix.orthoM(projection, 0, -h * aspect, h * aspect, -h, h, .2f, 25);
        Matrix.multiplyMM(transform, 0, projection, 0, view, 0);
        GLES20.glUseProgram(program);
        GLES20.glUniformMatrix4fv(mvp, 1, false, transform, 0);
        GLES20.glUniform3f(eye, x, y, z);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer);
        attribute(0, 3, 0);
        attribute(1, 3, 3 * Float.BYTES);
        attribute(2, 4, 6 * Float.BYTES);
        attribute(3, 1, 10 * Float.BYTES);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count);
    }

    private void attribute(int index, int components, int offset) {
        GLES20.glEnableVertexAttribArray(index);
        GLES20.glVertexAttribPointer(index, components, GLES20.GL_FLOAT, false, STRIDE, offset);
    }
}

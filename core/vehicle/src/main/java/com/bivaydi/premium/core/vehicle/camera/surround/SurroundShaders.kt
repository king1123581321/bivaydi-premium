package com.bivaydi.premium.core.vehicle.camera.surround

/**
 * GLSL ES 1.00 gölgelendiriciler: hem GLES 2.0 hem GLES 3.0 bağlamında derlenir (ES 3 bağlamı, 1.00 dilini de kabul eder).
 * Kâse izdüşümü [SurroundProjection] ile birebir aynıdır (Kotlin testleri bu matematiği sınar).
 */
internal object SurroundShaders {

    /** OES (kamera) → 2D doku kopyası: SurfaceTexture dönüşüm matrisi uygulanır. Sonuçta t=0 görüntünün ALTI. */
    const val COPY_VS = """
attribute vec2 aPos;
uniform mat4 uTexMatrix;
varying vec2 vTex;
void main() {
    vec2 tc = aPos * 0.5 + 0.5;
    vTex = (uTexMatrix * vec4(tc, 0.0, 1.0)).xy;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

    const val COPY_FS = """#extension GL_OES_EGL_image_external : require
precision mediump float;
uniform samplerExternalOES uTex;
varying vec2 vTex;
void main() {
    gl_FragColor = vec4(texture2D(uTex, vTex).rgb, 1.0);
}
"""

    const val BOWL_VS = """
attribute vec3 aPos;
uniform mat4 uMvp;
uniform mat3 uBody;
varying vec3 vBody;
varying vec3 vWorld;
void main() {
    vWorld = aPos;
    vBody = uBody * aPos;
    gl_Position = uMvp * vec4(aPos, 1.0);
}
"""

    const val BOWL_FS = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uTex0;
uniform sampler2D uTex1;
uniform sampler2D uTex2;
uniform sampler2D uTex3;
uniform vec3 uR[4];
uniform vec3 uD[4];
uniform vec3 uF[4];
uniform vec3 uC[4];
uniform vec4 uIntr[4];
uniform vec4 uK[4];
uniform vec4 uMisc[4];
uniform vec2 uSector[4];
uniform float uFeather;
uniform vec3 uTileA;
uniform vec3 uTileB;
uniform vec3 uHorizon;
varying vec3 vBody;
varying vec3 vWorld;

const float PI = 3.14159265;
const float TWO_PI = 6.28318531;

float wrapAngle(float a) { return a - TWO_PI * floor((a + PI) / TWO_PI); }

float sectorW(float phi, vec2 sec) {
    float d = abs(wrapAngle(phi - sec.x));
    return clamp((sec.y - d) / uFeather + 0.5, 0.0, 1.0);
}

// intr: (odak [genişlik/rad], cx, cy, en/boy); misc: (aynalı, maxTheta, kazanç, canlılık)
vec3 projectCam(vec3 p, vec3 R, vec3 D, vec3 F, vec3 C, vec4 intr, vec4 k, vec4 misc) {
    vec3 q = p - C;
    float x = dot(R, q);
    float y = dot(D, q);
    float z = dot(F, q);
    float rr = sqrt(x * x + y * y);
    float th = atan(rr, z);
    if (th > misc.y) return vec3(0.0);
    float t2 = th * th;
    float thd = th * (1.0 + t2 * (k.x + t2 * (k.y + t2 * (k.z + t2 * k.w))));
    float s = rr > 0.000001 ? thd / rr : 0.0;
    float u = intr.y + intr.x * x * s;
    float v = intr.z + intr.x * intr.w * y * s;
    if (misc.x > 0.5) u = 1.0 - u;
    float inside = step(0.0, u) * step(u, 1.0) * step(0.0, v) * step(v, 1.0);
    return vec3(u, v, inside);
}

vec3 groundTile(vec3 w) {
    vec2 g = abs(fract(w.xy) - 0.5);
    float line = smoothstep(0.455, 0.49, max(g.x, g.y));
    vec3 c = mix(uTileA, uTileB, line);
    return mix(c, uHorizon, smoothstep(0.0, 2.5, w.z));
}

void main() {
    vec3 p = vBody;
    float phi = atan(p.y, p.x);
    vec3 acc = vec3(0.0);
    float wsum = 0.0;
    vec3 pr;
    float w;

    pr = projectCam(p, uR[0], uD[0], uF[0], uC[0], uIntr[0], uK[0], uMisc[0]);
    w = sectorW(phi, uSector[0]) * pr.z * uMisc[0].w;
    if (w > 0.0) acc += w * uMisc[0].z * texture2D(uTex0, vec2(pr.x, 1.0 - pr.y)).rgb;
    wsum += w;

    pr = projectCam(p, uR[1], uD[1], uF[1], uC[1], uIntr[1], uK[1], uMisc[1]);
    w = sectorW(phi, uSector[1]) * pr.z * uMisc[1].w;
    if (w > 0.0) acc += w * uMisc[1].z * texture2D(uTex1, vec2(pr.x, 1.0 - pr.y)).rgb;
    wsum += w;

    pr = projectCam(p, uR[2], uD[2], uF[2], uC[2], uIntr[2], uK[2], uMisc[2]);
    w = sectorW(phi, uSector[2]) * pr.z * uMisc[2].w;
    if (w > 0.0) acc += w * uMisc[2].z * texture2D(uTex2, vec2(pr.x, 1.0 - pr.y)).rgb;
    wsum += w;

    pr = projectCam(p, uR[3], uD[3], uF[3], uC[3], uIntr[3], uK[3], uMisc[3]);
    w = sectorW(phi, uSector[3]) * pr.z * uMisc[3].w;
    if (w > 0.0) acc += w * uMisc[3].z * texture2D(uTex3, vec2(pr.x, 1.0 - pr.y)).rgb;
    wsum += w;

    vec3 ground = groundTile(vWorld);
    vec3 cam = wsum > 0.0001 ? acc / wsum : ground;
    gl_FragColor = vec4(mix(ground, clamp(cam, 0.0, 1.0), clamp(wsum, 0.0, 1.0)), 1.0);
}
"""

    /** Düz, üstten 2B araç silueti (model dosyası yok; prosedürel). aLocal: metre, araç merkezli. */
    const val CAR_VS = """
attribute vec2 aPos;
uniform mat4 uMvp;
varying vec2 vLocal;
void main() {
    vLocal = aPos;
    gl_Position = uMvp * vec4(aPos, 0.03, 1.0);
}
"""

    const val CAR_FS = """
precision mediump float;
uniform vec2 uHalf;       // (L/2, W/2)
uniform vec3 uPaint;
uniform vec3 uGlass;
uniform vec3 uAccent;     // far / ön ışık
varying vec2 vLocal;

float sdRoundRect(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

void main() {
    vec2 p = vLocal;
    float aa = 0.025;
    // Gövde: önü hafif daralan yuvarlak dikdörtgen
    float taper = 1.0 - 0.06 * smoothstep(1.3, uHalf.x, abs(p.x));
    vec2 bp = vec2(p.x, p.y / taper);
    float body = sdRoundRect(bp, uHalf, 0.42);
    float shadow = 1.0 - smoothstep(0.0, 0.35, body);
    float inBody = 1.0 - smoothstep(-aa, aa, body);

    // Aynalar
    vec2 mp = vec2(p.x - 0.95, abs(p.y) - (uHalf.y + 0.10));
    float mirror = 1.0 - smoothstep(-aa, aa, sdRoundRect(mp, vec2(0.09, 0.11), 0.06));

    vec3 col = uPaint * (0.92 + 0.08 * (1.0 - abs(p.y) / uHalf.y));
    // Kabin camı (ön cam + panoramik tavan + arka cam) ve tavan direkleri
    float cabin = sdRoundRect(p - vec2(-0.25, 0.0), vec2(1.55, uHalf.y - 0.2), 0.32);
    float inCabin = 1.0 - smoothstep(-aa, aa, cabin);
    float pillars = step(abs(p.x - 0.55), 0.06) + step(abs(p.x + 1.25), 0.07);
    vec3 glass = uGlass * (0.85 + 0.25 * smoothstep(-1.8, 1.3, p.x));
    col = mix(col, glass, inCabin * (1.0 - clamp(pillars, 0.0, 1.0) * 0.85));
    // Ön ışık çizgileri ve tam genişlik arka ışık bandı
    float head = step(uHalf.x - 0.14, p.x) * step(0.45, abs(p.y)) * step(abs(p.y), uHalf.y - 0.12);
    float tail = step(p.x, -uHalf.x + 0.08) * step(abs(p.y), uHalf.y - 0.15);
    col = mix(col, vec3(0.92, 0.96, 1.0), head * inBody);
    col = mix(col, uAccent, tail * inBody);

    float a = max(inBody, mirror);
    vec3 outCol = mix(vec3(0.0), col, a);
    float outA = max(a, shadow * 0.55);
    gl_FragColor = vec4(outCol, outA);
}
"""
}

/** Kâse ağı: düz elips disk + kavisli duvar (saf Kotlin, birim testli). */
object BowlMesh {
    class Mesh(val vertices: FloatArray, val indices: ShortArray) {
        val vertexCount: Int get() = vertices.size / 3
    }

    fun build(cal: SurroundCalibration, flatRings: Int = 24, wallRings: Int = 20, segments: Int = 128): Mesh {
        val rings = flatRings + wallRings
        val cols = segments + 1
        val v = FloatArray((rings + 1) * cols * 3)
        var k = 0
        for (i in 0..rings) {
            val r: Float; val z: Float
            if (i <= flatRings) {
                r = cal.flatRadiusM * i / flatRings; z = 0f
            } else {
                val t = (i - flatRings).toFloat() / wallRings
                r = cal.flatRadiusM + (cal.maxRadiusM - cal.flatRadiusM) * t
                z = cal.wallHeightM * t * t
            }
            for (j in 0..segments) {
                val a = (2.0 * Math.PI * j / segments)
                v[k++] = (r * cal.ellipseX * kotlin.math.cos(a)).toFloat()
                v[k++] = (r * kotlin.math.sin(a)).toFloat()
                v[k++] = z
            }
        }
        val idx = ShortArray(rings * segments * 6)
        var n = 0
        for (i in 0 until rings) for (j in 0 until segments) {
            val a = i * cols + j; val b = a + 1; val c = a + cols; val d = c + 1
            idx[n++] = a.toShort(); idx[n++] = c.toShort(); idx[n++] = b.toShort()
            idx[n++] = b.toShort(); idx[n++] = c.toShort(); idx[n++] = d.toShort()
        }
        return Mesh(v, idx)
    }
}

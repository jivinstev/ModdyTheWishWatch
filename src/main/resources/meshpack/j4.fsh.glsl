// J4, the fragment half: each pixel of the grown quad casts a ray from the eye into the creature's part boxes and
// their trees of triangles, and draws the nearest hit with its depth. Moddy patches these sections into the client's
// vanilla text fragment shader (species/mesh/MeshShaderPack): a pixel that is not a J4 map is drawn by the vanilla
// main, untouched. Only Moddy's own code is in this file.
//@helpers
// the colour this pixel writes: fogged as the world is, and in the two passes of the client's order-independent
// transparency where this client has them (its OIT_* switches)
void j4Emit(vec4 color, float sd, float cd, float depth) {
#ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(depth, color.a);
#else
#ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    vec4 fog = vec4(FogColor.rgb * color.a, FogColor.a);
#else
    vec4 fog = FogColor;
#endif
    fragColor = apply_fog(color, sd, cd, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart,
                          FogRenderDistanceEnd, fog);
#endif
}

int val(int i) {
    ivec3 c = ivec3(round(texelFetch(Sampler0, ivec2(i & 127, i >> 7), 0).rgb * 255.0));
    return (c.r + c.b) & 63;
}
int num2(int i) { return val(i) + 64 * val(i + 1); }

vec3 turnv(vec3 v, vec3 p, vec3 k, float t) {
    vec3 d = v - p;
    float c = cos(t), s = sin(t);
    return p + d * c + cross(k, d) * s + k * dot(k, d) * (1.0 - c);
}

mat3 rotY(float a) { return mat3(cos(a), 0.0, -sin(a), 0.0, 1.0, 0.0, sin(a), 0.0, cos(a)); }
mat3 rotZ(float a) { return mat3(cos(a), sin(a), 0.0, -sin(a), cos(a), 0.0, 0.0, 0.0, 1.0); }

float boxT(int node, vec3 o, vec3 inv, vec3 smin, vec3 sext, float slackK) {
    int a = 1024 + 12 * node;
    float sl = slackK > 0.0 ? float(val(a + 6)) * slackK : 0.0;
    vec3 bl = smin + vec3(val(a), val(a + 1), val(a + 2)) / 63.0 * sext - sl;
    vec3 bh = smin + vec3(val(a + 3), val(a + 4), val(a + 5)) / 63.0 * sext + sl;
    vec3 t0 = (bl - o) * inv, t1 = (bh - o) * inv;
    vec3 tn = min(t0, t1), tf = max(t0, t1);
    float tmin = max(max(tn.x, tn.y), tn.z);
    float tmax = min(min(tf.x, tf.y), tf.z);
    return tmax < max(tmin, 0.0) ? 1e30 : max(tmin, 0.0);
}

bool triHit(vec3 o, vec3 d, vec3 v0, vec3 v1, vec3 v2, inout float best, out vec3 nn) {
    nn = vec3(0.0);
    vec3 e1 = v1 - v0, e2 = v2 - v0;
    vec3 pv = cross(d, e2);
    float det = dot(e1, pv);
    if (abs(det) < 1e-14) { return false; }
    float id = 1.0 / det;
    vec3 tv = o - v0;
    float u = dot(tv, pv) * id;
    if (u < 0.0 || u > 1.0) { return false; }
    vec3 qv = cross(tv, e1);
    float v = dot(d, qv) * id;
    if (v < 0.0 || u + v > 1.0) { return false; }
    float tt = dot(e2, qv) * id;
    if (tt > 0.0 && tt < best) {
        best = tt;
        nn = cross(e1, e2);
        return true;
    }
    return false;
}

void meshMain() {
    vec2 ndc = gl_FragCoord.xy / ScreenSize * 2.0 - 1.0;

    vec4 b4 = mInvPV * vec4(ndc, 0.5, 1.0);
    vec3 ro = vec3(0.0);
    vec3 rd = b4.xyz / b4.w;
    if ((ModelViewMat * vec4(rd, 0.0)).z > 0.0) {
        rd = -rd;
    }
    mat3 B = rotY(mHR.x) * rotZ(mHR.y);
    mat3 Bt = transpose(B);
    vec3 lo = Bt * (ro - mC);
    vec3 ld = Bt * rd;
    float best = 1e30;
    vec3 hitN = vec3(0.0, 1.0, 0.0);
    int hitCol = 0;
    int nseg = isMesh - 1;

    float tseg[4];
    for (int s = 0; s < 4; s++) {
        tseg[s] = 1e30;
        if (s < nseg) {
            vec4 qa = mSeg[4 * s], qb = mSeg[4 * s + 1], qc = mSeg[4 * s + 2], qd = mSeg[4 * s + 3];
            float qth = qd.w;
            vec3 qpiv = vec3(qb.z, qb.w, qc.x);
            vec3 qo = abs(qth) > 1e-5 ? turnv(lo, qpiv, qc.yzw, -qth) : lo;
            vec3 qdd = abs(qth) > 1e-5 ? turnv(ld, vec3(0.0), qc.yzw, -qth) : ld;
            vec3 qinv = 1.0 / vec3(abs(qdd.x) < 1e-12 ? 1e-12 : qdd.x, abs(qdd.y) < 1e-12 ? 1e-12 : qdd.y,
                                   abs(qdd.z) < 1e-12 ? 1e-12 : qdd.z);

            vec3 qext = vec3(qa.w, qb.x, qb.y);
            vec3 qreach = max(abs(qa.xyz - qpiv), abs(qa.xyz + qext - qpiv));
            float qsl = abs(qth) * length(qreach);
            vec3 q0 = (qa.xyz - qsl - qo) * qinv, q1 = (qa.xyz + qext + qsl - qo) * qinv;
            vec3 qn = min(q0, q1), qf = max(q0, q1);
            float qmin = max(max(qn.x, qn.y), qn.z), qmax = min(min(qf.x, qf.y), qf.z);
            if (qmax >= max(qmin, 0.0)) {
                tseg[s] = boxT(int(qd.x + 0.5), qo, qinv, qa.xyz, qext, abs(qth) / 32.0);
            }
        }
    }
    if (min(min(tseg[0], tseg[1]), min(tseg[2], tseg[3])) >= 1e29) {
        discard;
    }
    int tri0 = num2(13) + 4096 * val(15);
    int vtx0 = num2(92) + 4096 * val(94);
    bool blocks = val(95) == 3;
    for (int it = 0; it < 4; it++) {
        int s = 0;
        for (int k = 1; k < 4; k++) {
            if (tseg[k] < tseg[s]) { s = k; }
        }
        if (tseg[s] >= best) { break; }
        tseg[s] = 2e30;

        vec4 sa = mSeg[4 * s], sb = mSeg[4 * s + 1], sc = mSeg[4 * s + 2], sd = mSeg[4 * s + 3];
        vec3 smin = sa.xyz;
        vec3 sext = vec3(sa.w, sb.x, sb.y);
        vec3 piv = vec3(sb.z, sb.w, sc.x);
        vec3 ax = sc.yzw;
        int n0 = int(sd.x + 0.5), n1 = int(sd.y + 0.5);
        bool skinned = sd.z > 0.5;
        float th = sd.w;

        vec3 o = abs(th) > 1e-5 ? turnv(lo, piv, ax, -th) : lo;
        vec3 d = abs(th) > 1e-5 ? turnv(ld, vec3(0.0), ax, -th) : ld;
        vec3 inv = 1.0 / vec3(abs(d.x) < 1e-12 ? 1e-12 : d.x, abs(d.y) < 1e-12 ? 1e-12 : d.y, abs(d.z) < 1e-12 ? 1e-12 : d.z);
        float slackK = abs(th) / 32.0;

        int stk[24];
        float stt[24];
        int sp = 0;
        int i = n0;
        int guard = 0;
        while (guard < 1024) {
            guard++;
            int a = 1024 + 12 * i;
            int cnt = val(a + 9);
            if (cnt == 0) {
                int l = i + 1, r = num2(a + 10);
                float tl = boxT(l, o, inv, smin, sext, slackK);
                float tq = boxT(r, o, inv, smin, sext, slackK);
                bool hl = tl < best, hr = tq < best;
                if (hl && hr) {
                    bool lf = tl <= tq;
                    stk[sp] = lf ? r : l;
                    stt[sp] = lf ? tq : tl;
                    sp = min(sp + 1, 23);
                    i = lf ? l : r;
                    continue;
                }
                if (hl) { i = l; continue; }
                if (hr) { i = r; continue; }
            } else if (blocks) {

                int blk = tri0 + num2(a + 10) + 4096 * (cnt >> 4);
                int nv = val(blk);
                int vs = skinned ? 7 : 6;
                bool turn = skinned && abs(th) > 1e-5;
                vec3 lv[16];
                for (int k = 0; k < 16; k++) {
                    if (k >= nv) { break; }
                    int va = blk + 1 + vs * k;
                    vec3 p = smin + vec3(num2(va), num2(va + 2), num2(va + 4)) / 4095.0 * sext;
                    if (turn) {
                        float w = float(val(va + 6)) / 63.0;
                        if (w < 0.999) { p = turnv(p, piv, ax, -(1.0 - w) * th); }
                    }
                    lv[k] = p;
                }
                int tb = blk + 1 + vs * nv;
                for (int j = 0; j < 15; j++) {
                    if (j >= (cnt & 15)) { break; }
                    int t = tb + 3 * j;
                    int p0 = val(t), p1 = val(t + 1);
                    vec3 nn;
                    if (triHit(o, d, lv[p0 & 15], lv[(p0 >> 4) | ((p1 & 3) << 2)], lv[p1 >> 2], best, nn)) {
                        hitN = B * (abs(th) > 1e-5 ? turnv(nn, vec3(0.0), ax, th) : nn);
                        hitCol = val(t + 2);
                    }
                }
            } else {
                int first = num2(a + 10);
                for (int j = 0; j < 8; j++) {
                    if (j >= cnt) { break; }

                    int t = tri0 + (vtx0 > 0 ? 7 : 12) * (first + j);
                    vec3 v0, v1, v2;
                    float w0 = 1.0, w1 = 1.0, w2 = 1.0;
                    if (vtx0 > 0) {
                        int ca = vtx0 + 7 * num2(t), cb = vtx0 + 7 * num2(t + 2), cc = vtx0 + 7 * num2(t + 4);
                        v0 = smin + vec3(num2(ca), num2(ca + 2), num2(ca + 4)) / 4095.0 * sext;
                        v1 = smin + vec3(num2(cb), num2(cb + 2), num2(cb + 4)) / 4095.0 * sext;
                        v2 = smin + vec3(num2(cc), num2(cc + 2), num2(cc + 4)) / 4095.0 * sext;
                        if (skinned && abs(th) > 1e-5) {
                            w0 = float(val(ca + 6)) / 63.0;
                            w1 = float(val(cb + 6)) / 63.0;
                            w2 = float(val(cc + 6)) / 63.0;
                        }
                    } else {
                        v0 = smin + vec3(val(t), val(t + 1), val(t + 2)) / 63.0 * sext;
                        v1 = smin + vec3(val(t + 3), val(t + 4), val(t + 5)) / 63.0 * sext;
                        v2 = smin + vec3(val(t + 6), val(t + 7), val(t + 8)) / 63.0 * sext;
                        if (skinned && abs(th) > 1e-5) {
                            int wa = val(t + 10), wb = val(t + 11);
                            w0 = float(wa & 15) / 15.0;
                            w1 = float((wa >> 4) | ((wb & 3) << 2)) / 15.0;
                            w2 = float(wb >> 2) / 15.0;
                        }
                    }
                    if (skinned && abs(th) > 1e-5) {
                        if (w0 < 0.999) { v0 = turnv(v0, piv, ax, -(1.0 - w0) * th); }
                        if (w1 < 0.999) { v1 = turnv(v1, piv, ax, -(1.0 - w1) * th); }
                        if (w2 < 0.999) { v2 = turnv(v2, piv, ax, -(1.0 - w2) * th); }
                    }
                    vec3 nn;
                    if (triHit(o, d, v0, v1, v2, best, nn)) {
                        hitN = B * (abs(th) > 1e-5 ? turnv(nn, vec3(0.0), ax, th) : nn);
                        hitCol = val(t + (vtx0 > 0 ? 6 : 9));
                    }
                }
            }
            bool more = false;
            while (sp > 0) {
                sp--;
                if (stt[sp] < best) { i = stk[sp]; more = true; break; }
            }
            if (!more) { break; }
        }
    }
    if (best >= 1e29) {
        discard;
    }
    vec3 p = ro + rd * best;
    vec4 clip = ProjMat * ModelViewMat * vec4(p, 1.0);

    float ndcz = clip.z / clip.w;
    float dep = gl_FragCoord.z > 0.7 ? ndcz * 0.5 + 0.5 : (gl_FragCoord.z < 0.4 ? 0.5 - ndcz * 0.5 : ndcz);
    gl_FragDepth = dep;
    vec3 n = normalize(hitN);
    if (dot(n, rd) > 0.0) {
        n = -n;
    }
    vec3 L0 = normalize(vec3(0.2, 1.0, -0.7));
    vec3 L1 = normalize(vec3(-0.2, 1.0, 0.7));
    float shade = min(1.0, (max(0.0, dot(L0, n)) + max(0.0, dot(L1, n))) * 0.6 + 0.4);
    vec3 rgb = vec3(val(260 + 3 * hitCol), val(261 + 3 * hitCol), val(262 + 3 * hitCol)) * 4.0 / 255.0;
    rgb = mix(rgb, vec3(1.0, 0.25, 0.25), 0.45 * mHurt);
    vec4 color = vec4(rgb * shade, 1.0) * mLight * ColorModulator;
    color.a = 1.0;
    j4Emit(color, fog_spherical_distance(p), fog_cylindrical_distance(p), dep);
}
//@end

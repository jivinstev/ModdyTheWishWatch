// J4, the vertex half: a detailed creature drawn from a map in an invisible item frame. The map's pixels carry the
// creature (its parts, their trees of triangles, its palette, its recent poses); the frame's quad is grown to cover the
// creature on screen, and the fragment half ray-casts it. Moddy patches these sections into the client's vanilla text
// vertex shader (maps are drawn with it) when it builds its shader pack (species/mesh/MeshShaderPack): the vanilla main
// runs first, then this code, which leaves every vertex that is not a J4 map as vanilla drew it. Only Moddy's own code
// is in this file. J4_LIGHT is replaced by the client's own light-map read for its version.
//@helpers
int val(int i) {
    ivec3 c = ivec3(round(texelFetch(Sampler0, ivec2(i & 127, i >> 7), 0).rgb * 255.0));
    return (c.r + c.b) & 63;
}
int num2(int i) { return val(i) + 64 * val(i + 1); }
int num3(int i) { return num2(i) + 4096 * val(i + 2); }
int entry(int k) { return (4 + k / 3) * 128 + 42 * (k - (k / 3) * 3); }

const float DELAY = 4.0;
//@body
    float ang[8];
    int sel[8];
    for (int j = 0; j < 8; j++) { ang[j] = 0.0; sel[j] = 0; }
    mC = vec3(0.0); mHR = vec2(0.0); mHurt = 0.0; mInvPV = mat4(1.0); mLight = vec4(1.0);
    if (textureSize(Sampler0, 0) == ivec2(128, 128) && val(0) == 37 && val(1) == 3 && val(2) == 58 && val(3) == 21) {
        isMesh = 1;
        if ((val(4) & 1) != 0) {
            gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        } else {

            float rt = GameTime * 24000.0 - DELAY;
            int ka = -1, kb = -1;
            float da = 1e9, db = -1e9;
            for (int k = 0; k < 8; k++) {
                float d = mod(rt - float(num3(entry(k))) + 12000.0, 24000.0) - 12000.0;
                if (d >= 0.0 && d < da) { da = d; ka = k; }
                if (d < 0.0 && d > db) { db = d; kb = k; }
            }
            float f = 0.0;
            if (ka < 0) { ka = kb; } else if (kb < 0) { kb = ka; } else { f = da / (da - db); }
            int ea = entry(ka), eb = entry(kb);
            vec3 pa = vec3(num3(ea + 3), num3(ea + 6), num3(ea + 9));
            vec3 pb = vec3(num3(eb + 3), num3(eb + 6), num3(eb + 9));
            vec3 rel = (mix(pa, pb, f) - 131072.0) / 4096.0;
            float ha = float(num2(ea + 12)) / 4096.0 * 6.2831853;
            float hb = float(num2(eb + 12)) / 4096.0 * 6.2831853;
            float dh = mod(hb - ha + 3.14159265, 6.2831853) - 3.14159265;
            float ra = (float(num2(ea + 14)) - 2048.0) / 2048.0 * 3.14159265;
            float rb = (float(num2(eb + 14)) - 2048.0) / 2048.0 * 3.14159265;
            mHR = vec2(ha + dh * f, mix(ra, rb, f));
            mHurt = float(val(ea + 16)) / 15.0;
            int np = min(8, val(5));
            for (int j = 0; j < 8; j++) {
                if (j < np) {
                    float aa = (float(num2(ea + 17 + 3 * j)) - 2048.0) / 2048.0 * 3.14159265;
                    float ab = (float(num2(eb + 17 + 3 * j)) - 2048.0) / 2048.0 * 3.14159265;
                    ang[j] = mix(aa, ab, f);
                    sel[j] = val((f < 0.5 ? ea : eb) + 19 + 3 * j);
                }
            }

            vec3 frameAt = Position - vec3(UV0.x - 0.5, -0.0234375, UV0.y - 0.5);
            mC = frameAt + rel;

            float R = float(num2(7)) / 256.0;
            vec3 cl = (vec3(num2(16), num2(9), num2(18)) - 2048.0) / 256.0;
            float ch = cos(mHR.x), sh = sin(mHR.x), cr = cos(mHR.y), sr = sin(mHR.y);
            vec3 rz = vec3(cr * cl.x - sr * cl.y, sr * cl.x + cr * cl.y, cl.z);
            vec3 centre = mC + vec3(ch * rz.x + sh * rz.z, rz.y, -sh * rz.x + ch * rz.z);
            mat4 PV = ProjMat * ModelViewMat;
            mInvPV = inverse(PV);
            mLight = J4_LIGHT;

            vec2 lo = vec2(1.0), hi = vec2(-1.0);
            bool near = false;
            for (int c = 0; c < 8; c++) {
                vec3 q = centre + R * vec3((c & 1) == 0 ? -1.0 : 1.0, (c & 2) == 0 ? -1.0 : 1.0, (c & 4) == 0 ? -1.0 : 1.0);
                vec4 k = PV * vec4(q, 1.0);
                if (k.w < 0.05) { near = true; }
                vec2 n = k.xy / max(k.w, 0.05);
                lo = min(lo, n); hi = max(hi, n);
            }
            if (near) { lo = vec2(-1.0); hi = vec2(1.0); }
            lo = clamp(lo, -1.0, 1.0); hi = clamp(hi, -1.0, 1.0);

            gl_Position = vec4(UV0.x < 0.5 ? lo.x : hi.x, UV0.y > 0.5 ? lo.y : hi.y, 0.6, 1.0);
        }
    }
    for (int s = 0; s < 16; s++) { mSeg[s] = vec4(0.0); }
    if (isMesh == 1) {
        int nseg = min(4, val(6));
        for (int s = 0; s < 4; s++) {
            if (s < nseg) {
                int base = 100 + 20 * s;
                int part = val(base);
                vec3 smin = (vec3(num2(base + 2), num2(base + 4), num2(base + 6)) - 2048.0) / 256.0;
                vec3 sext = vec3(num2(base + 8), num2(base + 10), num2(base + 12)) / 256.0;
                int pb = 20 + 9 * part;
                vec3 piv = (vec3(num2(pb), num2(pb + 2), num2(pb + 4)) - 2048.0) / 256.0;
                vec3 ax = normalize(vec3(val(pb + 6), val(pb + 7), val(pb + 8)) - 32.0);
                int sl = sel[part];
                if (sl == 1) { ax = vec3(-1.0, 0.0, 0.0); }
                else if (sl == 2) { ax = vec3(0.0, 1.0, 0.0); }
                else if (sl == 3) { ax = vec3(0.0, 0.0, -1.0); }
                mSeg[4 * s] = vec4(smin, sext.x);
                mSeg[4 * s + 1] = vec4(sext.y, sext.z, piv.x, piv.y);
                mSeg[4 * s + 2] = vec4(piv.z, ax);
                mSeg[4 * s + 3] = vec4(float(num2(base + 14)), float(num2(base + 16)), float(val(base + 1)),
                                       part > 0 ? ang[part] : 0.0);
            }
        }
        isMesh = 1 + nseg;
    }
//@end

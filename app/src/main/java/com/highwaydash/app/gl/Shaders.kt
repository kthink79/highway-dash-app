package com.highwaydash.app.gl

/**
 * v0.3.0 OpenGL ES 2.0 셰이더 모음.
 *
 * - LIT: 노면·차체·건물·경치 공용. 재질 플래그로 아스팔트 노이즈/젖은 노면 반사,
 *   창문 불빛(건물), 유리 반사, 수면 물결을 한 번에 처리한다.
 * - GLOW: 헤드라이트·네온·브레이크등·스피드 라인 같은 가산 혼합 빛.
 * - SKY: 화면 전체 하늘 그라데이션 + 지평선 광원 + 별.
 */
object Shaders {

    const val LIT_VS = """
        uniform mat4 uMVP;
        uniform mat4 uModel;
        uniform vec3 uCamera;
        attribute vec3 aPos;
        attribute vec3 aNormal;
        attribute vec3 aColor;
        attribute float aFlag;
        varying vec3 vNormal;
        varying vec3 vColor;
        varying float vFlag;
        varying vec3 vWorld;
        varying float vDist;
        void main() {
            // uMVP 는 이미 vp * uModel 이므로 정점 위치에는 한 번만 곱한다.
            vec4 wp = uModel * vec4(aPos, 1.0);
            vWorld = wp.xyz;
            // GLSL ES 1.00 에는 mat3(mat4) 변환이 없으므로 모델 회전을 직접 적용한다
            // (모델 행렬은 이동·회전만 쓰므로 정규화만으로 법선이 유지된다).
            vNormal = normalize((uModel * vec4(aNormal, 0.0)).xyz);
            vColor = aColor;
            vFlag = aFlag;
            vDist = length(wp.xyz - uCamera);
            gl_Position = uMVP * vec4(aPos, 1.0);
        }
    """

    const val LIT_FS = """
        precision mediump float;
        uniform vec3 uFogColor;
        uniform float uFogStart;
        uniform float uFogEnd;
        uniform vec3 uLightDir;
        uniform vec3 uCamera;
        uniform vec3 uSkyTop;
        uniform vec3 uSkyHorizon;
        uniform float uWet;
        uniform float uNight;
        // v0.5.0: 반투명 고스트 차량용 알파(보통 차체는 1.0).
        uniform float uAlpha;
        varying vec3 vNormal;
        varying vec3 vColor;
        varying float vFlag;
        varying vec3 vWorld;
        varying float vDist;

        float hash(vec2 p) {
            return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
        }

        void main() {
            vec3 n = normalize(vNormal);
            vec3 viewDir = normalize(uCamera - vWorld);
            vec3 sunDir = normalize(uLightDir);
            vec3 base = vColor;
            float emissive = 0.0;
            // 1.0 이면 아래 공통 조명식을 쓰지 않고 이 분기에서 만든 색을 그대로 쓴다(차체 도장).
            float raw = 0.0;

            if (vFlag > 0.5 && vFlag < 1.5) {
                // ---- 아스팔트: 자갈 노이즈 + 차선 방향 미세 줄무늬
                float grain = hash(floor(vWorld.xz * 7.0)) * 0.16 + hash(floor(vWorld.xz * 31.0)) * 0.06;
                base *= (0.86 + grain);
                // v0.9.0: 마른 노면에도 얇은 유광(레퍼런스의 매끈한 아스팔트) — 낮은 세기로 늘 깔고,
                //        비가 오면 길게 늘어난 반사광으로 강해진다.
                vec3 h = normalize(sunDir + viewDir);
                float spec = pow(max(dot(n, h), 0.0), 60.0);
                base += vec3(1.0, 0.97, 0.92) * spec * (0.26 + uWet * 1.9);
                // 물웅덩이(젖은 노면) 얼룩
                float puddle = smoothstep(0.72, 0.95, hash(floor(vWorld.xz * 0.8)));
                base += vec3(0.05, 0.07, 0.10) * puddle * uWet;
                // v0.6.0: 스침각(거의 눕어 보는 원거리 노면)에서 하늘빛이 비치는 젖은 반사
                // v0.9.0: 마른 날에도 옅게 남겨 노면이 하늘을 살짝 받게 한다.
                float fresRoad = pow(1.0 - max(dot(n, viewDir), 0.0), 5.0);
                base += mix(uSkyHorizon, uFogColor, 0.45) * fresRoad * (0.18 + uWet * 0.65);
            } else if (vFlag > 1.5 && vFlag < 2.5) {
                // ---- 발광(표지판·가로등·건물 불빛·차선)
                emissive = 1.0;
            } else if (vFlag > 2.5 && vFlag < 3.5) {
                // ---- 건물: 절차적 창문 그리드
                float floorY = floor(vWorld.y / 3.1);
                float winY = fract(vWorld.y / 3.1);
                float lateral = (abs(vNormal.x) > 0.5) ? vWorld.z : vWorld.x;
                float winX = fract(lateral / 4.4);
                float lit = step(0.42, hash(vec2(floorY, floor(lateral / 4.4))));
                float window = step(0.22, winY) * step(winY, 0.76) * step(0.18, winX) * step(winX, 0.72);
                vec3 warm = mix(vec3(1.0, 0.80, 0.46), vec3(0.62, 0.82, 1.0), hash(vec2(floorY, 3.0)));
                base += warm * window * lit * (0.55 + 0.45 * uNight);
                base *= 0.72;
            } else if (vFlag > 3.5 && vFlag < 4.5) {
                // ---- 유리: 어둡고 강한 반사
                vec3 h = normalize(sunDir + viewDir);
                float spec = pow(max(dot(n, h), 0.0), 90.0);
                base = mix(base * 0.30, uSkyHorizon * 0.85, 0.22);
                base += vec3(spec) * 1.05;
                emissive = 0.0;
            } else if (vFlag > 4.5 && vFlag < 5.5) {
                // ---- 수면: 잔물결 + 반사
                float ripple = sin(vWorld.x * 0.55 + vWorld.z * 0.9) * 0.5 + 0.5;
                vec3 h = normalize(sunDir + viewDir);
                float spec = pow(max(dot(n, h), 0.0), 24.0);
                base += vec3(0.10, 0.14, 0.20) * ripple;
                base += vec3(1.0, 0.86, 0.62) * spec * 0.85;
                emissive = 0.12;
            } else if (vFlag > 5.5 && vFlag < 6.5) {
                // ---- 차체 도장: 프레넬 림 + 하늘/지평선 환경 반사 + 클리어코트 스페큘러
                float ndv = max(dot(n, viewDir), 0.0);
                vec3 refl = reflect(-viewDir, n);
                float up = clamp(refl.y * 0.5 + 0.5, 0.0, 1.0);
                vec3 sky = mix(uSkyHorizon, uSkyTop, pow(up, 0.85));
                // 지평선 근처에서 밝게 번지는 빛 띠(도장에 비치는 조명·태양)
                sky += uSkyHorizon * (1.0 - smoothstep(0.0, 0.22, abs(refl.y))) * 0.65;
                float fres = pow(1.0 - ndv, 4.0);
                vec3 h = normalize(sunDir + viewDir);
                float coat = pow(max(dot(n, h), 0.0), 220.0);
                float broad = pow(max(dot(n, h), 0.0), 26.0);
                float body = max(dot(n, sunDir), 0.0);
                base = vColor * (0.26 + 0.62 * body + 0.10 * ndv);
                // v0.9.0: 메탈릭 도장 — 하늘·지평선 반사 비중을 높이고, 아래를 보는 반사에는
                //        노면 반사(어두운 회색)를 섞어 금속 플레이크처럼 음영이 흐르게 한다.
                base = mix(base, sky, 0.16 + 0.62 * fres);
                float ground = clamp(-refl.y * 2.2, 0.0, 1.0);
                base = mix(base, base * 0.62 + vec3(0.045, 0.050, 0.060), ground * 0.35 * (0.35 + fres));
                base += sky * fres * 0.55;
                base += vec3(1.0, 0.97, 0.90) * coat * (1.25 + 0.80 * uNight);
                base += vec3(1.0) * broad * 0.10;
                raw = 1.0;
            } else if (vFlag >= 7.5) {
                // ---- v0.6.0 접지 그림자: 조명·림라이트 없이 깔아 알파로만 어둡게 한다
                raw = 1.0;
            } else if (vFlag >= 6.5) {
                // ---- 고무·무광 몰딩: 거의 반사 없음
                base = base * (0.80 + 0.20 * max(dot(n, sunDir), 0.0));
                emissive = 0.0;
            }

            float diff = max(dot(n, sunDir), 0.0);
            float fog = clamp((vDist - uFogStart) / (uFogEnd - uFogStart), 0.0, 1.0);
            fog = fog * fog;
            vec3 lit;
            if (raw > 0.5) {
                // 이미 완성된 색(차체 도장·그림자)
                lit = base;
            } else if (emissive > 0.5) {
                lit = base * 1.45;
            } else {
                // v0.6.0: 반구 앰비언트(위를 보는 면은 하늘빛, 아래로 향한 면은 어둡게)
                //         + 실루엣 림라이트로 어두운 배경에서도 구조물 윤곽을 살린다.
                float hemi = 0.5 + 0.5 * n.y;
                vec3 ambient = mix(uFogColor * 0.42, uSkyHorizon * 0.55, hemi);
                float rim = pow(1.0 - max(dot(n, viewDir), 0.0), 3.5);
                lit = base * (0.34 + 0.62 * diff) + ambient * base * 0.55 + uSkyHorizon * rim * 0.14;
            }
            vec3 col = mix(lit, uFogColor, fog);
            gl_FragColor = vec4(col, uAlpha);
        }
    """

    const val GLOW_VS = """
        uniform mat4 uMVP;
        attribute vec3 aPos;
        attribute vec2 aUv;
        attribute vec4 aColor;
        varying vec4 vColor;
        varying vec2 vUv;
        void main() {
            vUv = aUv;
            vColor = aColor;
            gl_Position = uMVP * vec4(aPos, 1.0);
        }
    """

    /**
     * 빛무리 프래그먼트 셰이더.
     *
     * UV 중심에서 밝고 |uv| = 1 에서 완전히 사라진다(사각형 경계 제거).
     * 원뿔광처럼 uv 를 [0,1] 로 늘려 주면 길이 방향으로도 부드럽게 페이드된다.
     * UV 를 (0,0) 으로 준 정점은 감쇠 없이 균일하게 그려진다(스피드 라인·비).
     */
    const val GLOW_FS = """
        precision mediump float;
        varying vec4 vColor;
        varying vec2 vUv;
        void main() {
            float r2 = dot(vUv, vUv);
            // GLSL ES 1.00 은 edge0 >= edge1 인 smoothstep 을 정의하지 않는다(기기마다 결과가
            // 다르다). v0.3.3: (1.0 - smoothstep(0.25, 1.0, r2)) 로 뒤집어 쓴다.
            float fade = exp(-r2 * 3.6) * (1.0 - smoothstep(0.25, 1.0, r2));
            float a = vColor.a * fade;
            if (a < 0.002) discard;
            // 중심 심지(core)를 살짝 밝게 — 뿌연 원이 아니라 빛처럼 보이게 한다.
            vec3 rgb = vColor.rgb * (0.72 + 0.55 * exp(-r2 * 6.0));
            gl_FragColor = vec4(rgb, a);
        }
    """

    /**
     * v0.7.0: 안내판 텍스트 — 미리 그려 둔 아틀라스 비트맵을 그대로 붙인다.
     * 조명·안개를 계산하지 않으므로 먼 판에서도 글자가 뭉개지지 않고,
     * 알파 혼합으로 판 색과 자연스럽게 겹친다.
     */
    const val TEXT_VS = """
        uniform mat4 uMVP;
        attribute vec3 aPos;
        attribute vec2 aUv;
        varying vec2 vUv;
        void main() {
            vUv = aUv;
            gl_Position = uMVP * vec4(aPos, 1.0);
        }
    """

    const val TEXT_FS = """
        precision mediump float;
        uniform sampler2D uTex;
        uniform float uAlpha;
        varying vec2 vUv;
        void main() {
            vec4 c = texture2D(uTex, vUv);
            if (c.a < 0.02) discard;
            gl_FragColor = vec4(c.rgb, c.a * uAlpha);
        }
    """

    const val SKY_VS = """        uniform vec3 uHorizon;
        attribute vec3 aPos;
        varying vec3 vNd;
        void main() {
            vNd = aPos;
            gl_Position = vec4(aPos.xy, 0.9999, 1.0);
        }
    """

    const val SKY_FS = """
        precision mediump float;
        uniform vec3 uTop;
        uniform vec3 uHorizon;
        uniform vec3 uSunColor;
        uniform vec2 uSunScreen;
        uniform float uNight;
        // v0.6.0: 구름이 천천히 흘러가도록 시간(초)을 받는다.
        uniform float uTime;
        varying vec3 vNd;
        float hash(vec2 p) {
            return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
        }
        // 값 노이즈(격자 해시 4개를 부드럽게 섞는다) — 네모난 구름 방지
        float vnoise(vec2 p) {
            vec2 i = floor(p);
            vec2 f = fract(p);
            vec2 u = f * f * (3.0 - 2.0 * f);
            float a = hash(i);
            float b = hash(i + vec2(1.0, 0.0));
            float c = hash(i + vec2(0.0, 1.0));
            float d = hash(i + vec2(1.0, 1.0));
            return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
        }
        void main() {
            vec2 ndc = vNd.xy;
            float t = clamp(ndc.y * 0.5 + 0.5, 0.0, 1.0);
            vec3 col = mix(uHorizon, uTop, pow(t, 0.85));
            // 지평선 근처 따뜻한 빛 번짐
            float glow = 1.0 - smoothstep(0.0, 0.55, abs(ndc.y + 0.02));
            col += uSunColor * glow * 0.35;
            // 별(밤)
            vec2 sp = floor((ndc + 1.0) * 220.0);
            float star = step(0.9975, hash(sp));
            col += vec3(star) * uNight * smoothstep(0.05, 0.5, ndc.y);
            // v0.6.0: 구름 — 두 겹 노이즈를 시간에 따라 흑리고, 태양 쪽은 금방으로 물든다
            vec2 cp = vec2((ndc.x + 1.0) * 2.2, (ndc.y + 0.9) * 3.4) + vec2(uTime * 0.010, uTime * 0.004);
            float c1 = vnoise(cp);
            float c2 = vnoise(cp * 2.3 + vec2(3.1, 1.7));
            float cloud = smoothstep(0.56, 0.92, c1 * 0.68 + c2 * 0.32) * smoothstep(-0.02, 0.30, ndc.y);
            vec3 cloudCol = mix(vec3(0.62, 0.66, 0.74), uSunColor * 0.85 + vec3(0.20), glow * 0.9 + 0.1);
            col = mix(col, cloudCol, cloud * (0.55 - 0.30 * uNight));
            // 태양/달
            float d = length((ndc - uSunScreen) * vec2(1.0, 1.6));
            col += uSunColor * (1.0 - smoothstep(0.02, 0.11, d)) * 1.2;
            col += uSunColor * (1.0 - smoothstep(0.05, 0.40, d)) * 0.22;
            gl_FragColor = vec4(col, 1.0);
        }
    """
}

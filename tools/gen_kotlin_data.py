#!/usr/bin/env python3
"""routes.json -> FallbackRouteData.kt (내장 오프라인 경로 DB)."""
import json

data = json.load(open("/workspace/highway-dash-app/tools/routes.json"))
out = []
out.append("package com.highwaydash.app.route")
out.append("")
out.append("// 자동 생성 파일: tools/gen_routes.py (OSRM 실도로 경로 + 이동속도 어노테이션).")
out.append("// 네트워크가 없을 때도 항상 코스 1·2·3이 나오도록 실제 도로 형상을 내장한다.")
out.append("internal object FallbackRouteData {")
out.append("")
out.append("    data class RawPath(")
out.append("        val distanceMeters: Double,")
out.append("        val durationSeconds: Double,")
out.append("        val meanSpeedKmh: Double,")
out.append("        val encoded: String,")
out.append("    )")
out.append("")
out.append("    data class RawSegment(")
out.append("        val id: String,")
out.append("        val fromName: String,")
out.append("        val toName: String,")
out.append("        val paths: List<RawPath>,")
out.append("    )")
out.append("")
out.append("    val segments: List<RawSegment> = listOf(")
for seg in data:
    out.append(f"        RawSegment(")
    out.append(f'            id = "{seg["id"]}",')
    out.append(f'            fromName = "{seg["from"]}",')
    out.append(f'            toName = "{seg["to"]}",')
    out.append("            paths = listOf(")
    for i, p in enumerate(seg["paths"]):
        enc = p["encoded"]
        # 90자 안팎으로 잘라 여러 줄 문자열로 이어 붙인다.
        chunks = [enc[i:i + 88] for i in range(0, len(enc), 88)]
        out.append("                RawPath(")
        out.append(f'                    distanceMeters = {p["distance"]:.1f},')
        out.append(f'                    durationSeconds = {p["duration"]:.1f},')
        out.append(f'                    meanSpeedKmh = {p.get("meanSpeedKmh", 0.0):.1f},')
        out.append('                    encoded = ' + " + ".join(f'"{c}"' for c in chunks) + ",")
        out.append("                ),")
    out.append("            ),")
    out.append("        ),")
out.append("    )")
out.append("}")
open("/workspace/highway-dash-app/app/src/main/java/com/highwaydash/app/route/FallbackRouteData.kt", "w").write("\n".join(out) + "\n")
print("wrote", len(out), "lines;", len(data), "segments")

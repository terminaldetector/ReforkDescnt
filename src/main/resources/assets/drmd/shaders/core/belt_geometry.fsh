#version 150

in vec3 eyeRay;
in vec4 material;
in float hullSlice;
uniform int HullSlices;
uniform vec3 MoonDelta;
uniform float MoonGap;
uniform int ClipLunarSphere;
uniform vec3 LegacyMin;
uniform vec3 LegacyMax;
uniform float Exposure;
out vec4 fragColor;

// Both endpoints use eye-relative coordinates. The ray only covers the finite camera-to-fragment segment.
bool behindLegacyMoon(vec3 point) {
    float enter = 0.0, leave = 1.0;
    for (int i = 0; i < 3; i++) {
        if (abs(point[i]) < 0.000001) {
            if (LegacyMin[i] > 0.0 || LegacyMax[i] < 0.0) return false;
        } else {
            float a = LegacyMin[i] / point[i], b = LegacyMax[i] / point[i];
            enter = max(enter, min(a, b));
            leave = min(leave, max(a, b));
        }
    }
    if (ClipLunarSphere != 0) {
        float len = max(.001, length(point));
        float b = dot(MoonDelta, point / len);
        float disc = b*b - MoonGap;
        if (disc < 0.0) return false;
        enter = max(enter, (b - sqrt(disc))/len);
        leave = min(leave, (b + sqrt(disc))/len);
    }
    return enter < leave;
}

void main() {
    // Keep shared boundary faces when either neighbouring slice still exists.
    if (HullSlices != -1) {
        int lo = int(clamp(hullSlice - 0.0001, 0.0, 31.0));
        int hi = int(clamp(hullSlice + 0.0001, 0.0, 31.0));
        if ((HullSlices & ((1 << lo) | (1 << hi))) == 0) discard;
    }
    // At clear depth the lunar envelope has no distance buffer. Clip individual covered fragments.
    if (ClipLunarSphere == 0 && MoonGap >= 0.0) {
        float distance = length(eyeRay);
        float b = dot(MoonDelta, eyeRay / max(0.001, distance));
        float discriminant = b*b - MoonGap;
        if (b > 0.0 && discriminant >= 0.0 && MoonGap / (b + sqrt(discriminant)) < distance) discard;
    } else if (behindLegacyMoon(eyeRay)) discard;
    fragColor = vec4(material.rgb * Exposure, material.a);
}

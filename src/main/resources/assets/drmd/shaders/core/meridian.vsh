#version 150

in vec3 Position;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 LocalEye;
out vec3 localPoint;
flat out vec4 material;

void main() {
    localPoint = Position;
    material = Color;
    vec4 clip = ProjMat * ModelViewMat * vec4(Position - LocalEye, 1.0);
    // Reserve the last part of the depth range for the entire skyline.
    // Do not pull coincident proxy faces in front of loaded terrain.
    if (ProjMat[2][2] < -1.0 && ProjMat[3][2] < 0.0) {
        float farPlane = ProjMat[3][2] / (ProjMat[2][2] + 1.0);
        float start = 0.375 * farPlane;
        if (clip.w > start) {
            float centre = (ProjMat * ModelViewMat * vec4(-LocalEye, 1.0)).w;
            float t = clamp((clip.w - max(start, centre - 256.0)) / 512.0, 0.0, 1.0);
            float band = -ProjMat[3][2] * (1.0 / start - 1.0 / farPlane);
            clip.z = clip.w * (1.0 - band * (1.0 - t));
        }
    }
    gl_Position = clip;
}

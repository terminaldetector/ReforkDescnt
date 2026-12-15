#version 150

in vec3 Position;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 CenterDelta;
uniform vec3 ShellTerms;
out vec3 ray;

void main() {
    if (ShellTerms.x <= 0.0) {
        // Between the physical cube and its circumsphere the tangent cone covers the entire view.
        ray = (inverse(ModelViewMat) * vec4((inverse(ProjMat) * vec4(Position.xy, 0, 1)).xyz, 0)).xyz;
        gl_Position = vec4(Position.xy, 1, 1);
        return;
    }
    vec3 forward = normalize(CenterDelta);
    vec3 reference = abs(forward.y) < 0.9 ? vec3(0, 1, 0) : vec3(1, 0, 0);
    vec3 side = normalize(cross(forward, reference));
    vec3 up = cross(side, forward);
    // This square tightly encloses the physical sphere's tangent cone in every camera attitude.
    ray = forward * ShellTerms.y + (side * Position.x + up * Position.y) * ShellTerms.z;
    vec4 clip = ProjMat * ModelViewMat * vec4(ray, 0.0);
    gl_Position = vec4(clip.xy, clip.w, clip.w);
}

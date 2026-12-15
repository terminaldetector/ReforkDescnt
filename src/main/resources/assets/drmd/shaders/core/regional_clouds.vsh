#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 City;
uniform vec4 Coast;
flat out vec2 landmarkZ;
uniform vec3 PlanetAnchor;
uniform vec3 EyeOffset;
out vec2 front;
out vec4 light;
out vec3 district;
flat out vec3 origin;
flat out vec3 extent;
out vec3 segment;

void main() {
    vec3 p = Position;
    front = UV0;
    light = Color;
    origin = extent = segment = vec3(0);
    if (UV0.x > 0.0) {
        // RegionalCloudRenderer.volume encodes a conservative box, not a visible surface.
        int axes = int(UV0.x), tilt = int(UV0.y);
        extent = vec3(float(axes & 4095)*2., float(axes >> 12)*2., float(tilt & 1023)*.5);
        float yaw = float((tilt >> 10) & 8191) * (6.28318530718/8192.);
        vec3 up = normalize(PlanetAnchor + Position);
        vec3 pole = (tilt >> 23) != 0 ? vec3(0,0,1) : vec3(0,1,0);
        vec3 east = normalize(cross(pole,up));
        vec3 head = east*cos(yaw) + cross(up,east)*sin(yaw);
        mat3 frame = mat3(head, cross(up,head), up);
        int code = int(Color.g * 255. + .5);
        vec3 corner = vec3(code & 1, (code >> 1) & 1, (code >> 2) & 1)*2.0-1.;
        origin = ((EyeOffset-Position)*frame)/extent;
        segment = corner - origin;
        p += frame * (extent*corner);
        front = vec2(1. + float(code >> 3), 0.);
    }
    vec4 clip = ProjMat * ModelViewMat * vec4(p, 1.);
    gl_Position = vec4(clip.xy, clip.w, clip.w);
    district = p + City.xyz;
    landmarkZ = vec2((ProjMat * ModelViewMat * vec4(-City.xyz, 1.)).w,
                     (ProjMat * ModelViewMat * vec4(-Coast.xyz, 1.)).w);
}

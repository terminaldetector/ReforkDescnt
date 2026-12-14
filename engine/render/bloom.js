// The same fullscreen vertex shader drives the world trace and this purely
// screen-space pass. Mip levels filter emissive energy, never the base image.
export function makeBloom(g, vertex) {
  const program = g.createProgram()
  const f = g.createShader(g.FRAGMENT_SHADER)
  g.shaderSource(
    f,
    `#version 300 es
 precision highp float;
 uniform sampler2D frame;
 out vec4 result;
 void main(){
  vec2 uv=gl_FragCoord.xy/vec2(textureSize(frame,0));
  vec3 c=texelFetch(frame,ivec2(gl_FragCoord.xy),0).rgb;
  vec4 a=textureLod(frame,uv,2.),b=textureLod(frame,uv,3.8),d=textureLod(frame,uv,5.4);
  vec3 halo=.42*a.rgb*a.a+.78*b.rgb*b.a+1.1*d.rgb*d.a;
  result=vec4(c+(1.-c)*min(halo,vec3(.58)),1.);
 }`,
  )
  g.compileShader(f)
  g.attachShader(program, vertex)
  g.attachShader(program, f)
  g.linkProgram(program)
  if (!g.getProgramParameter(program, g.LINK_STATUS))
    throw Error(g.getShaderInfoLog(f) || g.getProgramInfoLog(program))
  g.useProgram(program)
  g.uniform1i(g.getUniformLocation(program, 'frame'), 3)
  const buffer = g.createFramebuffer()
  let width, height, texture
  return {
    begin(w, h) {
      g.bindFramebuffer(g.FRAMEBUFFER, buffer)
      g.activeTexture(g.TEXTURE3)
      if (w !== width || h !== height) {
        width = w
        height = h
        if (texture) g.deleteTexture(texture)
        texture = g.createTexture()
        g.bindTexture(g.TEXTURE_2D, texture)
        g.texStorage2D(g.TEXTURE_2D, Math.min(7, 1 + Math.floor(Math.log2(Math.max(w, h)))), g.RGBA8, w, h)
        for (const k of [g.TEXTURE_WRAP_S, g.TEXTURE_WRAP_T])
          g.texParameteri(g.TEXTURE_2D, k, g.CLAMP_TO_EDGE)
        g.texParameteri(g.TEXTURE_2D, g.TEXTURE_MIN_FILTER, g.LINEAR_MIPMAP_LINEAR)
        g.framebufferTexture2D(g.FRAMEBUFFER, g.COLOR_ATTACHMENT0, g.TEXTURE_2D, texture, 0)
        if (g.checkFramebufferStatus(g.FRAMEBUFFER) !== g.FRAMEBUFFER_COMPLETE)
          throw Error('WebGL • framebuffer')
      }
    },
    end() {
      g.bindFramebuffer(g.FRAMEBUFFER, null)
      g.generateMipmap(g.TEXTURE_2D)
      g.useProgram(program)
      g.drawArrays(g.TRIANGLES, 0, 3)
    },
  }
}

#version 330
// a stand-in written for MeshShaderPackTest
layout(location = 8) flat in int isMesh;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) in vec4 vertexColor;
#endif
layout(location = 1) in vec2 texCoord0;
layout(location = 0) out vec4 fragColor;
void main() {
    vec4 color = (isMesh == 1 ? vec4(1.0) : texture(Sampler0, texCoord0));
    fragColor = color;
}

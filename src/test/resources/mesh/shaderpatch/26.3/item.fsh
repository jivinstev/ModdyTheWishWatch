#version 330
// a stand-in written for MeshShaderPackTest
#ifndef OIT_ALPHA_ONLY
layout(location = 0) in vec4 vertexColor;
#endif
layout(location = 1) in vec2 texCoord0;
layout(location = 0) out vec4 fragColor;
void main() {
    vec4 color = texture(Sampler0, texCoord0);
    fragColor = color;
}

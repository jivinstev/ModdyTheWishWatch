#version 330
// a stand-in written for MeshShaderPackTest
flat in int isMesh;

in vec4 vertexColor;
in vec2 texCoord0;
out vec4 fragColor;
void main() {
    vec4 color = (isMesh == 1 ? vec4(1.0) : texture(Sampler0, texCoord0));
    fragColor = color * vertexColor;
}

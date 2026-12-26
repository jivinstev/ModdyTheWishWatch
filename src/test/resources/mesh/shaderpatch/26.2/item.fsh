#version 330
// a stand-in written for MeshShaderPackTest
in vec4 vertexColor;
in vec2 texCoord0;
out vec4 fragColor;
void main() {
    vec4 color = texture(Sampler0, texCoord0);
    fragColor = color * vertexColor;
}

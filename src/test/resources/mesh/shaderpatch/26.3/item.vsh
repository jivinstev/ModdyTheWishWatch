#version 330
// a stand-in written for MeshShaderPackTest: the anchors J3's patch needs, none of Mojang's code
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 0) out vec4 vertexColor;
void main() {
    int i = gl_VertexID;
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vertexColor = Color;
}

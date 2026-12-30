package com.agentkosticka;

import com.mojang.blaze3d.vertex.VertexConsumer;

/** Keeps vanilla orb billboard vertices and RGB while multiplying their native alpha. */
public final class OrbAlphaVertex implements VertexConsumer {
    private final VertexConsumer out;
    private final int alpha;
    public OrbAlphaVertex(VertexConsumer out,int alpha) { this.out=out; this.alpha=alpha; }
    @Override public VertexConsumer addVertex(float x,float y,float z){out.addVertex(x,y,z);return this;}
    @Override public VertexConsumer setColor(int r,int g,int b,int a){out.setColor(r,g,b,(a*alpha+127)/255);return this;}
    @Override public VertexConsumer setColor(int c){out.setColor(GhostAppearance.tint(c,((c>>>24)*alpha+127)/255));return this;}
    @Override public VertexConsumer setUv(float u,float v){out.setUv(u,v);return this;}
    @Override public VertexConsumer setUv1(int u,int v){out.setUv1(u,v);return this;}
    @Override public VertexConsumer setUv2(int u,int v){out.setUv2(u,v);return this;}
// @since 26.3
    @Override public VertexConsumer setUv3(float u,float v){out.setUv3(u,v);return this;}
// @end
    @Override public VertexConsumer setNormal(float x,float y,float z){out.setNormal(x,y,z);return this;}
    @Override public VertexConsumer setLineWidth(float w){out.setLineWidth(w);return this;}
}

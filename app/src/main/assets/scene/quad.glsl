#version 300 es
precision highp float;in vec2 q;out vec4 O;uniform sampler2D a,b;uniform vec4 c;uniform vec2 f;uniform vec3 k;uniform float tiles;uniform int mode;
float hash(float n){return fract(sin(n*127.1)*43758.5453);}
// One of the car's pictures, moved sideways by "far" of the way to its neighbour, so that two of them lie on top of each other.
vec4 cell(sampler2D s,float n,float far){vec2 i=vec2(mod(n,tiles),floor(n/tiles));vec2 e=clamp(q+vec2(far*k.z*clamp((q.y-k.x)/(k.y-k.x),0.,1.),0.),.003,.997);return texture(s,(i+e)/tiles);}
void main(){if(mode==0){vec4 t=texture(a,q);float A=t.a*c.a;O=vec4(t.rgb*c.rgb*A,A);}
 else if(mode==1){float d=length(q*2.-1.),v=max(0.,1.-d);O=vec4(c.rgb*(pow(v,2.6)+.9*exp(-d*d*42.)),0.);}
 else if(mode==2){float x=abs(q.x*2.-1.);O=vec4(c.rgb*pow(max(0.,1.-x),1.6)*pow(1.-q.y,1.8)*smoothstep(0.,.03,q.y),0.);}
 else if(mode==3){vec4 s=cell(a,f.x,f.y),t=cell(b,f.x+1.,f.y-1.);s.rgb*=s.a;t.rgb*=t.a;O=mix(s,t,smoothstep(.3,.7,f.y));O.rgb=min(O.rgb*c.rgb,O.a);}
 else if(mode==4){O=vec4(mix(cell(a,f.x,f.y).rgb,cell(b,f.x+1.,f.y-1.).rgb,smoothstep(.3,.7,f.y))*c.rgb,0.);}
 else if(mode==5){float v=0.;for(int i=0;i<3;i++){float n=float(i),s=150.+n*110.;vec2 p=q;p.x+=(p.y*.05+n*.17);float col=floor(p.x*s),h=hash(col+n*71.);float y=fract(p.y*(1.1+h*.6)-f.x*(1.9+h*.9+n*.3)+h*9.);v+=smoothstep(.86,.985,y)*(1.-smoothstep(.985,1.,y))*step(.5,h)*smoothstep(.5,.1,abs(fract(p.x*s)-.5))*(.30-n*.07);}O=vec4(c.rgb*v,0.);}
 else if(mode==7){float d=length(q*2.-1.),A=c.a*pow(max(0.,1.-d),1.5);O=vec4(c.rgb*A,A);}
 else{float d=length((q-vec2(.5,.46))*vec2(1.15,1.));O=vec4(0.,0.,0.,smoothstep(.45,.95,d)*.5);}}

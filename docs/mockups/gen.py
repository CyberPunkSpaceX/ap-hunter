import math
CSS = """
*{box-sizing:border-box;margin:0;padding:0}
body{background:transparent;font-family:Roboto,'Noto Sans','DejaVu Sans',Arial,sans-serif;-webkit-font-smoothing:antialiased}
.phone{width:360px;height:780px;background:#0E1116;color:#E8ECF2;display:flex;flex-direction:column;overflow:hidden;border-radius:28px;border:6px solid #2a2f38;position:relative}
.sb{height:26px;display:flex;justify-content:space-between;align-items:center;padding:0 16px;font-size:12px;color:#E8ECF2}
.content{flex:1;overflow:hidden;padding:10px 12px 0}
.tabs{display:flex;background:#181D25}
.tabs div{flex:1;text-align:center;padding:13px 0;font-size:13px;font-weight:700;color:#8C96A5}
.tabs div.on{color:#39D0C8}
.h1{font-size:22px;font-weight:700}
.dim{color:#8C96A5}
.row{display:flex;align-items:center;gap:6px}
.chip{display:inline-block;background:#252C38;color:#E8ECF2;border-radius:16px;padding:5px 11px;font-size:12.5px;white-space:nowrap}
.chip.on{background:#39D0C8;color:#0E1116}
.chips{display:flex;gap:6px;overflow:hidden;margin:7px 0}
.btn{background:#39D0C8;color:#0E1116;font-weight:700;border-radius:8px;padding:8px 13px;font-size:14px;white-space:nowrap}
.card{background:#181D25;border-radius:10px;padding:9px 12px;margin-bottom:6px}
.input{background:#252C38;border-radius:8px;padding:10px 12px;font-size:14px;color:#8C96A5}
.mono{font-family:'DejaVu Sans Mono',monospace}
.s{font-size:12.5px}.xs{font-size:11.5px}
.good{color:#4CD964}.ok{color:#C6D94C}.warn{color:#FFB020}.bad{color:#FF4D4D}.acc{color:#39D0C8}.info{color:#5AA9FF}
.b{font-weight:700}
.bar{height:4px;border-radius:2px;background:linear-gradient(90deg,#0E1116,#39D0C8,#0E1116);margin:5px 0}
"""
def rc(r):
    return 'good' if r>=-55 else 'ok' if r>=-67 else 'warn' if r>=-75 else 'bad'
def page(name, body, tab, extra_css=''):
    tabs=''.join(f'<div class="{"on" if t==tab else ""}">{t}</div>' for t in ['Scan','Find AP','Channels','Health','Tools'])
    html=f'''<!doctype html><html><head><meta charset="utf-8"><style>{CSS}{extra_css}</style></head><body>
<div class="phone"><div class="sb"><span>9:41</span><span>▾ ◢ ▮ 87%</span></div><div class="content">{body}</div><div class="tabs">{tabs}</div></div></body></html>'''
    open(name+'.html','w').write(html)

def aprow(ssid,bssid,vendor,rssi,ch,band,w,sec,std,extra='',tag='',tagc='acc',star=False):
    t=f'<div class="{tagc} s b">{tag}</div>' if tag else ''
    return f'''<div class="card"><div class="row" style="justify-content:space-between"><span class="b" style="font-size:16px">{"★ " if star else ""}{ssid}</span><span class="b {rc(rssi)}" style="font-size:16px">{rssi} dBm</span></div>
<div class="dim s mono">{bssid}  {vendor}</div><div class="dim s">ch {ch} · {band} · {w} MHz · {sec} · {std}{extra}</div>{t}</div>'''

# ---------- scan
body=f'''<div class="row" style="justify-content:space-between"><div class="row"><img src="logo.png" style="height:22px"><span class="b" style="font-size:14px;white-space:nowrap">&nbsp;AP Hunter</span></div>
<div class="row"><span class="chip on">Auto</span><span class="btn" style="padding:7px 9px;font-size:13px">Scan now</span></div></div>
<div class="bar"></div>
<div class="dim xs" style="margin:3px 0 7px">14 of 63 BSSIDs · 4 SSIDs · update #27, 2s ago<br>Tap an AP to hunt it · long-press for save / trust / filter</div>
<div class="input">Filter: SSID, BSSID (aa:bb:cc…), vendor, AP name</div>
<div class="chips"><span class="chip">All vendors</span><span class="chip on">Cisco / Meraki</span><span class="chip">Aruba / HPE</span><span class="chip">Ubiquiti</span></div>
<div class="chips" style="margin-top:0"><span class="chip on">All bands</span><span class="chip">2.4 GHz</span><span class="chip">5 GHz</span><span class="chip">Group by AP</span></div>
{aprow("CorpWiFi","70:db:98:4c:1a:2f","Cisco Systems, Inc",-48,36,"5 GHz",40,"WPA2/3-Enterprise","Wi-Fi 6/6E"," · load 23% / 14 clients · AP name: AP-B2-3F-EAST","Physical AP: 2 radios (2.4/5 GHz) · 8 BSSIDs · 4 SSIDs")}
{aprow("Guest","70:db:98:4c:1a:2e","Cisco Systems, Inc",-48,36,"5 GHz",40,"Open","Wi-Fi 6/6E","","★ Bldg 2, 3F east hallway: replace (AP2802I)",star=True)}
{aprow("CorpWiFi","0c:8d:db:91:07:c3","Cisco Meraki",-63,149,"5 GHz",80,"WPA2/3-Enterprise","Wi-Fi 6/6E"," · load 41% / 22 clients")}
{aprow("CorpWiFi","e2:55:3d:18:6b:20","Cisco Meraki (inferred)",-71,6,"2.4 GHz",20,"WPA2-Personal","Wi-Fi 4","","⚠ EVIL TWIN? Your SSID from an untrusted AP","bad")}
'''
page('scan',body,'Scan')

# ---------- find (gauge)
def gauge(value, rssi):
    cx,cy,r,sw=168,175,135,30
    segs=''
    stops=[(47,107,255),(47,211,255),(255,225,77),(255,138,31),(255,45,45)]
    def col(t):
        x=t*(len(stops)-1); i=min(int(x),len(stops)-2); f=x-i
        a,b=stops[i],stops[i+1]; return '#%02x%02x%02x'%tuple(int(a[k]*(1-f)+b[k]*f) for k in range(3))
    n=60
    for i in range(n):
        t0=i/n; t1=(i+1)/n+0.004
        a0=math.pi+t0*math.pi; a1=math.pi+t1*math.pi
        x0,y0=cx+r*math.cos(a0),cy+r*math.sin(a0); x1,y1=cx+r*math.cos(a1),cy+r*math.sin(a1)
        op=1 if t0<=value else 0.22
        segs+=f'<path d="M{x0:.1f},{y0:.1f} A{r},{r} 0 0,1 {x1:.1f},{y1:.1f}" stroke="{col(t0)}" stroke-width="{sw}" fill="none" opacity="{op}"/>'
    a=math.pi+value*math.pi; L=r-24
    pk=math.pi+0.86*math.pi
    segs+=f'<line x1="{cx+(r-15)*math.cos(pk):.1f}" y1="{cy+(r-15)*math.sin(pk):.1f}" x2="{cx+(r+15)*math.cos(pk):.1f}" y2="{cy+(r+15)*math.sin(pk):.1f}" stroke="#fff" stroke-width="3" opacity=".8"/>'
    segs+=f'<line x1="{cx}" y1="{cy}" x2="{cx+L*math.cos(a):.1f}" y2="{cy+L*math.sin(a):.1f}" stroke="#fff" stroke-width="4" stroke-linecap="round"/><circle cx="{cx}" cy="{cy}" r="7" fill="#fff"/>'
    segs+=f'<text x="{cx}" y="{cy-45}" text-anchor="middle" font-size="54" font-weight="700" fill="{col(value)}">{rssi}</text><text x="{cx}" y="{cy-20}" text-anchor="middle" font-size="15" fill="#E8ECF2">dBm (smoothed)</text>'
    return f'<svg width="336" height="200" viewBox="0 0 336 200">{segs}</svg>'
body=f'''<div class="h1">Find AP</div>
<div class="row" style="margin:8px 0"><div class="input mono" style="flex:1;color:#E8ECF2">70:db:98:4c:1a:2f</div><span class="btn">Hunt</span></div>
<div class="bar"></div>
<div class="card"><div class="b" style="font-size:18px">CorpWiFi</div><div class="dim s">70:db:98:4c:1a:2f · Cisco Systems, Inc<br>ch 36 · 5 GHz · 40 MHz · WPA2/3-Enterprise<br>AP name: AP-B2-3F-EAST<br>Tracking 8 BSSIDs across 2 band(s) of this AP</div></div>
{gauge(0.74,-46)}
<div class="b" style="text-align:center;font-size:18px;color:#FF7A22;margin:2px 0 8px">HOT</div>
<div style="font-size:14px;line-height:1.45">▲ Getting warmer (+5 dB)<br>Peak so far: -44 dBm<br>Rough distance: ~2.8 m (9 ft) (±50%, walls lie)<br>Samples: 31 · last reading 1s ago<br><span class="acc">📡 Next scan in ~2s</span></div>
<div class="chips" style="margin-top:10px"><span class="chip on">🔊 Sound</span><span class="chip on">📳 Vibrate</span><span class="chip on">Track: whole AP</span></div>
'''
page('find',body,'Find AP')

# ---------- channels
def chgraph():
    W,H=336,240; left=30; top=16; bottom=H-22
    def fx(f): return left+(f-2400)/96*(W-left-4)
    def fy(r): return bottom-((max(0,min(75,r+100)))/75)*(bottom-top)
    s=''
    for db in range(-90,-29,10):
        y=fy(db); s+=f'<line x1="{left}" y1="{y}" x2="{W}" y2="{y}" stroke="#252C38"/><text x="{left-4}" y="{y+3}" font-size="9" fill="#8C96A5" text-anchor="end">{db}</text>'
    for ch in range(1,15):
        f=2484 if ch==14 else 2407+5*ch; s+=f'<text x="{fx(f)}" y="{H-6}" font-size="9" fill="#8C96A5" text-anchor="middle">{ch}</text>'
    aps=[("CorpWiFi +3",2412,20,-58,'#39D0C8'),("CorpWiFi +3",2437,20,-49,'#FF5DD5'),("Neighbor",2437,20,-66,'#FFB020'),
         ("CorpWiFi +3",2462,20,-61,'#6CE36C'),("rogue-ish",2422,20,-71,'#FF4D4D'),("Lobby-TV",2452,40,-77,'#5AA9FF')]
    for n,f,w,r,c in aps:
        hw=11 if w==20 else w/2
        x1,x2=fx(f-hw),fx(f+hw); y=fy(r); sh=(x2-x1)*.18
        d=f'M{x1},{bottom} C{x1+sh*.6},{y} {x1+sh},{y} {x1+sh*1.5},{y} L{x2-sh*1.5},{y} C{x2-sh},{y} {x2-sh*.6},{y} {x2},{bottom}'
        s+=f'<path d="{d}" fill="{c}" fill-opacity=".15" stroke="{c}" stroke-width="1.5"/><text x="{(x1+x2)/2}" y="{y-4}" font-size="9.5" fill="{c}" text-anchor="middle">{n}</text>'
    return f'<svg width="{W}" height="{H}">{s}</svg>'
def chcard(ch,air,airc,line):
    return f'<div class="card"><div class="row" style="justify-content:space-between"><span class="b" style="font-size:17px">Ch {ch}</span><span class="b s {airc}">beacons {air}%</span></div><div class="dim s">{line}</div></div>'
body=f'''<div class="h1">Channels</div>
<div class="chips"><span class="chip on">2.4 GHz</span><span class="chip">5 GHz</span><span class="chip">6 GHz</span></div>
{chgraph()}
<div style="height:6px"></div>
{chcard(6,"26.3","bad","9 BSSIDs · 3 radios (3 loud) · 7 SSIDs · strongest -49 dBm<br>Max SSIDs on one radio: 7<br><span class='warn'>Utilization 58% (19 clients, per CorpWiFi)</span>")}
{chcard(1,"8.1","good","4 BSSIDs · 1 radio (1 loud) · 4 SSIDs · strongest -58 dBm<br>Max SSIDs on one radio: 4<br>Utilization 22% (6 clients, per CorpWiFi)")}
'''
page('channels',body,'Channels')

# ---------- health
def fcard(sev,col,title,detail):
    return f'<div class="card" style="border:1px solid {col}"><div class="b xs" style="color:{col}">{sev}</div><div class="b" style="font-size:15px">{title}</div><div class="dim s" style="margin-top:3px">{detail}</div></div>'
body=f'''<div class="row" style="justify-content:space-between"><span class="h1">Health check</span><span class="btn">Re-scan</span></div>
<div class="dim xs" style="margin:4px 0 9px">63 BSSIDs · 9 SSIDs · 2 critical · 3 warnings · update #27, 4s ago</div>
{fcard("CRITICAL","#FF4D4D","7 SSIDs on one radio (ch 6, 2.4 GHz)","AP \"AP-B2-3F-EAST\" Cisco radio 70:db:98:4c:1ax (-49 dBm) broadcasts: CorpWiFi, Guest, Voice, IoT, Printers, Cameras, Lab. Its beacons alone burn ≈20.5% of airtime… keep it to 3–4 SSIDs per radio.")}
{fcard("CRITICAL","#FF4D4D","1 untrusted BSSID broadcasts YOUR SSID","Possible evil twin / rogue AP:<br>• CorpWiFi e2:55:3d:18:6b:20 (unknown vendor, -71 dBm, ch 6)")}
{fcard("WARNING","#FFB020","Ch 6 (2.4 GHz) is 58% busy","Reported by CorpWiFi via the BSS Load element, with 19 associated clients.")}
{fcard("WARNING","#FFB020","Ch 3 (2.4 GHz) overlaps ch 1, 6","Channel 3 isn't one of 1/6/11, so it partially overlaps its neighbours. Move it to 1, 6 or 11.")}
'''
page('health',body,'Health')

# ---------- tools
def tool(t,d): return f'<div class="card"><div class="b" style="font-size:15.5px">{t}</div><div class="dim s">{d}</div></div>'
body=f'''<img src="logo.png" style="height:60px;margin:4px 0 2px"><div class="b" style="font-size:20px;margin-bottom:10px">AP Hunter toolkit</div>
{tool("🗺&nbsp; Floor-plan heatmap","Tap where you stand while walking; get a heatmap and an estimated AP spot.")}
{tool("★&nbsp; Saved APs &amp; rogue watch","Tagged APs with locations/notes, plus allow-list alerts for unknown APs and evil twins.")}
{tool("🚶&nbsp; Walk test: roaming + coverage holes","Logs roams, catches sticky clients and ping-pong, beeps below your threshold.")}
{tool("📶&nbsp; Connection tester","Gateway/DNS/internet ping, jitter, loss, DNS timing, iPerf3 upload/download.")}
{tool("📸&nbsp; Survey snapshots","Save the RF picture before and after a change, then compare.")}
{tool("📄&nbsp; Export reports","Scan as CSV, health report as CSV or PDF.")}
'''
page('tools',body,'Tools')

# ---------- heatmap
def heat():
    W,H=336,420
    s=f'<rect width="{W}" height="{H}" fill="#e9e6df"/>'
    walls=[(10,10,316,400),(10,10,140,150),(150,10,176,150),(10,160,100,120),(110,160,216,120),(10,290,316,120)]
    for x,y,w,h in walls: s+=f'<rect x="{x}" y="{y}" width="{w}" height="{h}" fill="none" stroke="#555" stroke-width="3"/>'
    for t,x,y in [("Conf A",60,30),("Open office",230,30),("Server",40,180),("Kitchen",160,180),("Lobby",160,310)]:
        s+=f'<text x="{x}" y="{y}" font-size="11" fill="#666">{t}</text>'
    s+='<defs><radialGradient id="h"><stop offset="0" stop-color="#FF2D2D" stop-opacity=".75"/><stop offset=".35" stop-color="#FF8A1F" stop-opacity=".6"/><stop offset=".6" stop-color="#FFE14D" stop-opacity=".45"/><stop offset=".85" stop-color="#2FD3FF" stop-opacity=".35"/><stop offset="1" stop-color="#2F6BFF" stop-opacity="0"/></radialGradient></defs>'
    s+='<ellipse cx="230" cy="95" rx="190" ry="210" fill="url(#h)"/>'
    pts=[(40,380,-79),(120,370,-75),(230,370,-71),(300,350,-69),(300,250,-62),(200,240,-60),(60,240,-72),(80,90,-66),(260,70,-47),(200,120,-52),(300,130,-50)]
    def col(r):
        v=max(0,min(1,(r+92)/62)); 
        return '#2F6BFF' if v<.25 else '#2FD3FF' if v<.45 else '#FFE14D' if v<.62 else '#FF8A1F' if v<.8 else '#FF2D2D'
    for x,y,r in pts:
        s+=f'<circle cx="{x}" cy="{y}" r="9" fill="{col(r)}" stroke="#0E1116" stroke-width="1.5"/><text x="{x}" y="{y-13}" font-size="10" text-anchor="middle" fill="#111">{r}</text>'
    cx,cy=262,92
    s+=f'<circle cx="{cx}" cy="{cy}" r="16" fill="none" stroke="#FF2020" stroke-width="3"/><line x1="{cx-26}" y1="{cy}" x2="{cx+26}" y2="{cy}" stroke="#FF2020" stroke-width="3"/><line x1="{cx}" y1="{cy-26}" x2="{cx}" y2="{cy+26}" stroke="#FF2020" stroke-width="3"/><rect x="{cx-128}" y="{cy-50}" width="104" height="18" rx="4" fill="#fff" opacity=".85"/><text x="{cx-76}" y="{cy-37}" font-size="12" font-weight="700" fill="#D00" text-anchor="middle">AP probably here</text>'
    return f'<svg width="{W}" height="{H}" style="border-radius:6px">{s}</svg>'
body=f'''<div class="h1">Floor-plan heatmap</div>
<div class="chips"><span class="chip">🖼 Load floor plan</span><span class="chip">🎯 Pick AP</span><span class="chip on">Whole AP</span><span class="chip">↶ Undo</span></div>
<div class="b" style="font-size:14px">AP: CorpWiFi 70:db:98:4c:1a:2f (+7 sibling BSSIDs)  now -47 dBm</div>
<div class="dim s" style="margin:2px 0 8px">11 points (11 hear this AP) · update #44, 1s ago<br>Tap the plan where you're standing to add a point.</div>
{heat()}
'''
page('heatmap',body,'Tools')

# ---------- walk
def spark():
    import random; random.seed(4)
    W,H=336,110; pts=[]; v=-58
    for i in range(120):
        v+=random.uniform(-2.2,2.2)
        if 60<i<75: v-=1.3
        if 75<=i<80: v+=4
        v=max(-88,min(-45,v)); pts.append(v)
    def y(r): return H-((min(65,max(0,r+95)))/65)*H
    d='M'+' L'.join(f'{i*W/119:.1f},{y(p):.1f}' for i,p in enumerate(pts))
    t=y(-70)
    return f'<svg width="{W}" height="{H}"><rect width="{W}" height="{H}" fill="#181D25"/><rect y="{t}" width="{W}" height="{H-t}" fill="#FF4D4D" opacity=".15"/><line x1="0" y1="{t}" x2="{W}" y2="{t}" stroke="#FF4D4D"/><text x="4" y="{t-3}" font-size="10" fill="#8C96A5">-70 dBm</text><path d="{d}" fill="none" stroke="#39D0C8" stroke-width="2"/></svg>'
ev=[("14:22:41","acc","Roamed 70:db:98:4c:1a:2f (-74 dBm, ch 36) → 0c:8d:db:91:07:c3 (-58 dBm, ch 149)"),
    ("14:22:12","bad","Coverage hole: 9s below -70 dBm (worst -78 dBm)"),
    ("14:21:50","warn","Sticky client: stuck on 70:db:98:4c:1a:2f at -76 dBm for 14s while 0c:8d:db:91:07:c3 offers -59 dBm."),
    ("14:20:03","acc","Roamed 0c:8d:db:91:07:c0 (-71 dBm, ch 1) → 70:db:98:4c:1a:20 (-55 dBm, ch 6)"),
    ("14:19:30","dim","Walk test started (hole threshold -70 dBm)")]
evs=''.join(f'<div class="s {c}" style="margin-bottom:5px">{t}&nbsp; {x}</div>' for t,c,x in ev)
body=f'''<div class="h1">Walk test</div>
<div class="chips"><span class="btn">■ Stop</span><span class="chip on">🔔 Hole alarm</span><span class="chip">Clear</span><span class="chip">⤓ CSV</span></div>
<div class="chips"><span class="dim s" style="align-self:center">Alarm below:</span><span class="chip">-65</span><span class="chip">-67</span><span class="chip on">-70</span><span class="chip">-75</span></div>
<div class="b ok" style="font-size:40px">-61 dBm</div>
<div class="dim s">CorpWiFi · 0c:8d:db:91:07:c3 Cisco Meraki<br>ch 149 · link 866 Mbps</div>
<div style="margin:8px 0">{spark()}</div>
<div class="b" style="font-size:14px;margin-bottom:8px">Roams: 2 · Coverage holes: 1 · Sticky: 1 · Ping-pong: 0</div>
{evs}'''
page('walk',body,'Tools')

# ---------- nettest
def pc(t,line,v,c):
    return f'<div class="card"><div class="b" style="font-size:15px">{t}</div><div class="dim s">{line}</div><div class="b s {c}">{v}</div></div>'
body=f'''<div class="h1">Connection tester</div>
<div style="font-size:13.5px;margin:6px 0 10px">Wi-Fi: CorpWiFi · 0c:8d:db:91:07:c3<br>-58 dBm · ch 149 · link 866 Mbps<br>IP 10.20.3.41 · gateway 10.20.0.1 · DNS 10.20.0.10</div>
<span class="btn">Run ping + DNS tests</span><div style="height:8px"></div>
{pc("Gateway  10.20.0.1","avg 3.1 ms · min 1.8 · max 9.4 · jitter 1.2 ms · loss 0% (ICMP)","healthy","good")}
{pc("DNS server  10.20.0.10","avg 4.0 ms · min 2.2 · max 31.7 · jitter 4.9 ms · loss 0% (ICMP)","healthy","good")}
{pc("Internet (Cloudflare)  1.1.1.1","avg 18.6 ms · min 14.9 · max 61.0 · jitter 12.3 ms · loss 5% (ICMP)","5% loss; high jitter: voice/video will stutter","bad")}
<div class="b" style="font-size:18px;margin-top:10px">iPerf3 throughput</div>
<div class="row" style="margin:6px 0"><div class="input" style="flex:1;color:#E8ECF2">10.20.0.50</div><div class="input" style="width:70px;color:#E8ECF2">5201</div></div>
<div class="row"><span class="btn">⬆ Upload</span><span class="btn">⬇ Download</span><span class="chip">Stop</span></div>
<div class="b acc" style="font-size:15px;margin-top:8px">Download 412.7 Mbps over 10 s</div>
<div class="s" style="margin-top:4px">14:31:02  Upload 287.4 Mbps over 10 s (at -58 dBm, link 866 Mbps)</div>'''
page('nettest',body,'Tools')

# ---------- setup: throttling (android settings look)
ST = """.set{background:#101418;height:100%;padding:8px 4px}.it{padding:13px 12px;border-bottom:1px solid #1e242c}.it .t{font-size:15px}.it .d{font-size:12.5px;color:#8C96A5;margin-top:2px}
.tg{width:38px;height:22px;border-radius:11px;background:#3a414c;position:relative;flex-shrink:0}.tg:after{content:'';position:absolute;left:3px;top:3px;width:16px;height:16px;border-radius:8px;background:#9aa3ae}
.tg.on{background:#39D0C8}.tg.on:after{left:19px;background:#fff}.hl{outline:3px solid #FF5DD5;outline-offset:-3px;border-radius:10px;background:#1b2128}"""
body='''<div class="set"><div style="font-size:22px;padding:6px 12px 12px">← Developer options</div>
<div class="dim xs b" style="padding:4px 12px;color:#39D0C8">NETWORKING</div>
<div class="it row" style="justify-content:space-between"><div><div class="t">Wireless display certification</div></div><div class="tg"></div></div>
<div class="it row" style="justify-content:space-between"><div><div class="t">Enable Wi-Fi verbose logging</div></div><div class="tg"></div></div>
<div class="it row hl" style="justify-content:space-between"><div><div class="t b">Wi-Fi scan throttling</div><div class="d">Reduces battery drain &amp; improves network performance</div></div><div class="tg"></div></div>
<div class="it row" style="justify-content:space-between"><div><div class="t">Wi-Fi non-persistent MAC randomization</div></div><div class="tg"></div></div>
<div class="it row" style="justify-content:space-between"><div><div class="t">Mobile data always active</div></div><div class="tg on"></div></div>
<div style="margin:18px 12px 0;background:#181D25;border-radius:10px;padding:12px;font-size:13px;line-height:1.5"><b class="acc">Turn this OFF.</b> With throttling on, Android allows only 4 scans per 2 minutes, and Find AP updates every ~30 s. With it off, you get an update every 2–4 s.<br><span class="dim">Unlock: Settings → About phone → tap Build number 7×.</span></div></div>'''
open('throttling.html','w').write(f'<!doctype html><html><head><meta charset="utf-8"><style>{CSS}{ST}</style></head><body><div class="phone"><div class="sb"><span>9:41</span><span>▾ ◢ ▮ 87%</span></div><div class="content" style="padding:0">{body}</div></div></body></html>')

# ---------- setup: permission
PD=""".dlg{position:absolute;left:18px;right:18px;top:200px;background:#252b33;border-radius:26px;padding:22px 20px;color:#E8ECF2}
.opt{display:flex;flex-direction:column;align-items:center;gap:6px;font-size:13px}.circ{width:96px;height:96px;border-radius:48px;background:#1a1f26;border:3px solid #39D0C8;display:flex;align-items:center;justify-content:center;font-size:34px}
.circ.off{border-color:#3a414c;opacity:.6}.choice{background:#1a1f26;border-radius:22px;padding:13px;text-align:center;font-size:14.5px;margin-top:8px;color:#39D0C8}"""
body='''<div style="opacity:.25;padding:12px"><div class="h1">AP Hunter</div><div class="card" style="height:80px;margin-top:20px"></div><div class="card" style="height:80px"></div><div class="card" style="height:80px"></div></div>
<div class="dlg"><div style="text-align:center;font-size:26px">📍</div><div style="text-align:center;font-size:18px;margin:8px 0 18px">Allow <b>AP Hunter</b> to access this device's location?</div>
<div class="row" style="justify-content:space-around;margin-bottom:12px"><div class="opt"><div class="circ">🎯</div><b>Precise</b></div><div class="opt"><div class="circ off">🗺</div>Approximate</div></div>
<div class="choice" style="outline:3px solid #FF5DD5">While using the app</div><div class="choice">Only this time</div><div class="choice">Don't allow</div></div>'''
open('permission.html','w').write(f'<!doctype html><html><head><meta charset="utf-8"><style>{CSS}{PD}</style></head><body><div class="phone"><div class="sb"><span>9:41</span><span>▾ ◢ ▮ 87%</span></div><div class="content" style="padding:0;position:relative">{body}</div></div></body></html>')

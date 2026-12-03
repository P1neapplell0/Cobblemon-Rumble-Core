'use strict';
const byId = id => document.getElementById(id);
const unit = pixels => 'calc(var(--u) * ' + pixels + ')';
function limb(x, y, width, height, depth, u, v, angle) {
  const part = document.createElement('div');
  part.className = 'limb';
  Object.assign(part.style, {left:unit(x), top:unit(y), width:unit(width), height:unit(height), transformOrigin:'50% 8%', transform:'rotateZ('+angle+'deg)'});
  for (const [faceWidth, faceHeight, tx, ty, rotation, offset] of [
    [width,height,u+depth,v+depth,'',depth/2], [depth,height,u,v+depth,'rotateY(-90deg)',width/2],
    [depth,height,u+depth+width,v+depth,'rotateY(90deg)',width/2], [width,depth,u+depth,v,'rotateX(90deg)',height/2],
    [width,height,u+2*depth+width,v+depth,'rotateY(180deg)',depth/2], [width,depth,u+depth+width,v,'rotateX(-90deg)',height/2]]) {
    const face = document.createElement('i'); face.className = 'face';
    Object.assign(face.style,{width:unit(faceWidth), height:unit(faceHeight),left:unit((width-faceWidth)/2),top:unit((height-faceHeight)/2),backgroundSize:unit(64)+' '+unit(64),backgroundPosition:unit(-tx)+' '+unit(-ty),transform:rotation+' translateZ('+unit(offset)+')'});
    part.append(face);
  }
  byId('trainer').append(part);
}
limb(-4,0,8,8,8,0,0,-5); limb(-4,8,8,12,4,16,16,0);
limb(-8,8,4,12,4,40,16,24); limb(4,8,4,12,4,32,48,-35);
limb(-4,20,4,12,4,0,16,6); limb(0,20,4,12,4,16,48,-6);

const members = [ ['青岚','路卡利欧','steve','lucario','8/3/3','2,486','1,640','96 MVP'], ['赤羽','喷火龙','alex','charizard','6/7/2','2,110','2,030','83'], ['星铃','甲贺忍蛙','kai','greninja','4/6/5','1,730','1,350','79'], ['白露','皮卡丘','ari','pikachu','3/5/4','1,260','1,842','74'] ];
for (const [name,mon,face,species,...stats] of members) {
  const row=document.querySelector('tbody').insertRow();
  for (const [label,sprite] of [[name,'face-'+face],[mon,'head-'+species]]) {
    const cell=row.insertCell(), img=new Image(); img.src='../frontier-console/assets/'+sprite+'.png'; img.alt=''; cell.append(img,label);
  }
  for (const stat of stats) row.insertCell().textContent=stat;
}
let timers=[], audio, master, muted=false, victory=true;
function unlock(){
  if(!audio){audio=new AudioContext();master=audio.createGain();master.connect(audio.destination);}
  audio.resume(); master.gain.value=muted?0:1;
}
function tone(freq,end,delay,duration,volume,type){
  if(!audio || muted)return;
  const oscillator=audio.createOscillator(), gain=audio.createGain(), time=audio.currentTime+delay;
  oscillator.type=type; oscillator.frequency.setValueAtTime(freq,time); oscillator.frequency.exponentialRampToValueAtTime(end,time+duration);
  gain.gain.setValueAtTime(.001,time); gain.gain.exponentialRampToValueAtTime(volume,time+.012); gain.gain.exponentialRampToValueAtTime(.001,time+duration);
  oscillator.connect(gain);gain.connect(master);oscillator.start(time);oscillator.stop(time+duration+.01);
}
function scene(which, cues=true){
  const stage=byId('stage');stage.dataset.scene='';void stage.offsetWidth;stage.dataset.scene=which;
  document.querySelectorAll('[data-jump]').forEach(button=>button.setAttribute('aria-current',button.dataset.jump===which));
  if(!cues)return;
  if(which==='result'){
    tone(145,42,0,.36,.23,'sine');
    (victory?[392,494,659,784]:[370,311,247,185]).forEach((pitch,i)=>tone(pitch,pitch*.998,.10+i*.11,i===3?.65:.24,.095,'triangle'));
  }else if(which==='hero'){tone(523,784,0,.38,.10,'triangle');tone(1047,1047,.18,.5,.045,'sine');}
  else tone(520,420,0,.12,.045,'sine');
}
function clearTimers(){timers.forEach(clearTimeout);timers=[];}
function title(){byId('stage').classList.toggle('loss',!victory);byId('word').textContent=victory?'VICTORY':'DEFEAT';byId('resultTeam').textContent=victory?'BLUE TEAM':'RED TEAM';byId('verdict').textContent=victory?'胜利':'失败';}
function play(win){unlock();clearTimers();victory=win;title();scene('result');timers=[setTimeout(()=>scene('hero'),2100),setTimeout(()=>scene('scores'),6200)];}
byId('win').onclick=()=>play(true);byId('loss').onclick=()=>play(false);
byId('sound').onclick=()=>{muted=!muted;unlock();byId('sound').textContent=muted?'音效 关':'音效 开';byId('sound').setAttribute('aria-pressed',!muted);};
document.querySelectorAll('[data-jump]').forEach(button=>button.onclick=()=>{unlock();clearTimers();scene(button.dataset.jump);});
title();scene('result',false);

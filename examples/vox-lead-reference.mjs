// SPDX-License-Identifier: GPL-3.0-or-later
// DX Jungle / Dev-Monkey — Studio reference bd1b5d743bd2c3bd1684df4c09b55b3c1af85064.
// Radio VOX keying signal, not part of the JL1 waveform/protocol.
// Repeated, phase-continuous 600–2400 Hz sweep avoids looking like the
// repeating OFDM preamble. A steady tone can falsely acquire JL1 sync.
export const JL_VOX_LOW_HZ=600,JL_VOX_HIGH_HZ=2400,JL_VOX_SWEEP_MS=20;
export function withVoxLead(audio,leadMs,sampleRate=12000){
 if(!(audio instanceof Float32Array)||!Number.isFinite(leadMs)||leadMs<0||leadMs>2000||!Number.isFinite(sampleRate)||sampleRate<6000)throw Error('Invalid VOX audio parameters');
 const count=Math.round(sampleRate*leadMs/1000);if(!count)return audio;
 let peak=0;for(const value of audio)peak=Math.max(peak,Math.abs(value));
 const result=new Float32Array(count+audio.length),ramp=Math.min(Math.round(sampleRate*.01),Math.floor(count/2)),period=Math.max(1,Math.round(sampleRate*JL_VOX_SWEEP_MS/1000));let phase=0;
 for(let i=0;i<count;i++){
  const edge=ramp?Math.min(1,i/ramp,(count-1-i)/ramp):1,envelope=.5-.5*Math.cos(Math.PI*edge);
  const frequency=JL_VOX_LOW_HZ+(JL_VOX_HIGH_HZ-JL_VOX_LOW_HZ)*(i%period)/period;phase+=2*Math.PI*frequency/sampleRate;
  result[i]=Math.sin(phase)*peak*.5*envelope;
 }
 result.set(audio,count);return result;
}

// Offline reference checks, no radio/network/browser required.
import fs from 'node:fs';import assert from 'node:assert/strict';
import {withVoxLead} from '../examples/vox-lead-reference.mjs';
const fixtures=JSON.parse(fs.readFileSync(new URL('../docs/fixtures/studio-handoff-v1.json',import.meta.url),'utf8'));
assert.equal(fixtures.publicTestData,true);
for(const sample of fixtures.vox){const input=new Float32Array(sample.input),out=withVoxLead(input,sample.leadMs,sample.sampleRate);assert.equal(out.length,sample.outputSamples);assert.deepEqual(out.subarray(sample.leadSamples),input);for(const point of sample.samples)assert.ok(Math.abs(out[point.index]-point.value)<=sample.tolerance);}
assert.equal(withVoxLead(new Float32Array([0,1,0]),0).length,3);
console.log('PASS public VOX reference: 250/1000/2000 ms sample points and unchanged data tails');

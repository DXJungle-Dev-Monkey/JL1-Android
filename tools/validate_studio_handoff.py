"""Offline functional checks of public Studio/Android fixtures. Standard library only."""
import json, math, struct, unittest, zlib
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
DATA=json.loads((ROOT/'docs/fixtures/studio-handoff-v1.json').read_text(encoding='utf-8'))
def frame(hextext):
    raw=bytes.fromhex(hextext)
    assert raw[:2]==b'JL' and raw[2]>>4==1
    assert zlib.crc32(raw[:-4])==int.from_bytes(raw[-4:],'big')
    pos=10;source=raw[pos+1:pos+1+raw[pos]].decode();pos+=1+raw[pos]
    dest=raw[pos+1:pos+1+raw[pos]].decode();pos+=1+raw[pos]
    size=int.from_bytes(raw[pos:pos+2],'big');pos+=2
    assert pos+size+4==len(raw) and size<=180
    return {'type':raw[2]&15,'flags':raw[3],'id':int.from_bytes(raw[6:8],'big'),
            'index':raw[8],'count':raw[9],'source':source,'dest':dest,'payload':raw[pos:pos+size]}
def message(frames,type_):
    parts=[frame(value) for value in frames]
    assert len(parts)==parts[0]['count'] and all(p['type']==type_ and p['flags']&1 for p in parts)
    assert sorted(p['index'] for p in parts)==list(range(len(parts)))
    return b''.join(p['payload'] for p in sorted(parts,key=lambda p:p['index'])).decode('utf-8')
class StudioHandoff(unittest.TestCase):
    def test_vox(self):
        self.assertTrue(DATA['publicTestData'])
        for case in DATA['vox']:
            rate=case['sampleRate'];count=round(rate*case['leadMs']/1000);ramp=min(round(rate*.010),count//2);period=max(1,round(rate*.020));phase=0.;peak=max(map(abs,case['input']));out=[]
            for i in range(count):
                edge=min(1,i/ramp,(count-1-i)/ramp) if ramp else 1
                phase+=2*math.pi*(600+1800*(i%period)/period)/rate
                value=math.sin(phase)*peak*.5*(.5-.5*math.cos(math.pi*edge))
                out.append(struct.unpack('<f',struct.pack('<f',value))[0])
            out.extend(case['input']);self.assertEqual(len(out),case['outputSamples'])
            for sample in case['samples']:self.assertAlmostEqual(out[sample['index']],sample['value'],delta=case['tolerance'])
            self.assertEqual(out[count:],case['input'])
    def test_request(self):
        sample=DATA['bbs']['request'];text=message(sample['framesHex'],11);self.assertEqual(text,sample['json']);obj=json.loads(text)
        self.assertEqual(obj['operation'],'command');self.assertEqual(obj['command'],'POST');self.assertEqual(len(obj['token']),48)
    def test_response(self):
        sample=DATA['bbs']['response'];text=message(sample['framesHex'],12);self.assertEqual(text,sample['wire']);self.assertIn('🐒',json.loads(text)['text'])
    def test_ack(self):
        sample=DATA['bbs']['ack']
        for name in ['partial','complete']:
            ack=frame(sample[name+'FrameHex']);self.assertEqual(ack['type'],13);self.assertEqual(len(ack['payload']),8)
            self.assertEqual(int.from_bytes(ack['payload'][:2],'big'),sample['messageId']);self.assertEqual(int.from_bytes(ack['payload'][2:6],'big'),sample[name+'Bitmap'])
if __name__=='__main__':unittest.main()

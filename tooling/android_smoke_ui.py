#!/usr/bin/env python3
"""Finding, tapping and typing through native UI on a disposable emulator, shared by the smoke scripts."""
import argparse,re,subprocess,sys,time,xml.etree.ElementTree as E
from pathlib import Path
def configure(description=__doc__):
 global a
 parser=argparse.ArgumentParser(description=description)
 parser.add_argument('--serial',required=True)
 parser.add_argument('--output',type=Path,required=True)
 a=parser.parse_args()
 if not re.fullmatch(r'emulator-\d+',a.serial):
  parser.error('Use a disposable emulator')
 if sys.flags.optimize:
  parser.error('Assertions must remain enabled in this smoke test')
 a.output.mkdir(parents=True,exist_ok=True)
 return a

def adb(*args,raw=False):
 r=subprocess.run(['adb','-s',a.serial,*args],stdout=subprocess.PIPE,stderr=subprocess.PIPE,check=True,timeout=25)
 return r.stdout if raw else r.stdout.decode()
def nodes():
 for attempt in range(8):
  try:
   result=adb('shell','uiautomator','dump','/sdcard/of-smoke.xml')
   if 'dumped to:' not in result:raise ValueError('UI tree not ready')
   return list(E.fromstring(adb('shell','cat','/sdcard/of-smoke.xml')).iter('node'))
  except (subprocess.CalledProcessError,E.ParseError,ValueError):
   if attempt==7:raise
   time.sleep(.5)
def find(t,attr='text',prefix=False):
 for _ in range(6):
  ns=nodes();found=[n for n in ns if (n.get(attr,'').startswith(t) if prefix else n.get(attr,'').strip()==t)]
  if found:return found
  time.sleep(.3)
 (a.output/'failure.xml').write_text(adb('shell','cat','/sdcard/of-smoke.xml'));raise AssertionError((t,attr))
def bounds(n):return tuple(map(int,re.findall(r'\d+',n.get('bounds'))))
def ensure_visible(t,attr='text',prefix=False):
 for _ in range(5):
  ns=nodes()
  matches=[n for n in ns if (n.get(attr,'').startswith(t) if prefix else n.get(attr,'').strip()==t)]
  # Compose can expose an 11px sliver behind the anchored footer as a node.
  if any(bounds(n)[3]-bounds(n)[1]>=30 for n in matches):return
  scrolls=[n for n in ns if n.get('class')=='android.widget.ScrollView']
  if not scrolls:return
  n=max(scrolls,key=lambda n:bounds(n)[3]-bounds(n)[1]);l,top,r,b= bounds(n)
  x=(l+r)//2;h=b-top
  adb('shell','input','swipe',str(x),str(top+int(h*.85)),str(x),str(top+int(h*.2)),'300')
def tap(t,attr='text',prefix=False,last=False):
 ensure_visible(t,attr,prefix)
 n=find(t,attr,prefix)[-1 if last else 0];x,y,r,b=bounds(n);assert b-y>=30,'Control clipped: '+t
 adb('shell','input','tap',str((x+r)//2),str((y+b)//2))
def enter(t,value,attr='text'):
 tap(t,attr)
 def focused():
  fields=[n for n in nodes() if n.get('class')=='android.widget.EditText' and n.get('focused')=='true']
  assert len(fields)==1, 'Expected one focused input'
  return fields[0].get('text','')
 # Separate key events and wait for Compose/IME state instead of assuming an event burst cleared text.
 for _ in range(3):
  old=focused()
  if not old:break
  adb('shell','input','keyevent','123')
  count=min(len(old)+3,250)
  adb('shell','for i in '+ ' '.join(str(n) for n in range(count)) +'; do input keyevent 67; done')
 assert focused()=='', 'Old input text remains: '+t
 adb('shell','input','text',str(value).replace(' ','%s'))
 assert focused()==str(value), 'Replacement input differs: '+t
 adb('shell','input','keyevent','4')
def capture(name):
 nodes();(a.output/(name+'.png')).write_bytes(adb('exec-out','screencap','-p',raw=True));(a.output/(name+'.xml')).write_text(adb('shell','cat','/sdcard/of-smoke.xml'))
def state():
 from storage_snapshot import snapshot_data
 root=E.fromstring(adb('shell','run-as','org.openfactor.app','cat','shared_prefs/open_factor.xml'));return snapshot_data(root, adb)
def launch():
 adb('shell','am','force-stop','org.openfactor.app');adb('shell','am','start','-n','org.openfactor.app/.MainActivity')

package local.c2.perch;
import java.util.*;
class Check {
 static int count;
 static void test(boolean b){if(!b)throw new AssertionError("case "+(count+1));count++;}
 static long ist(int y,int mo,int d,int h,int mi){
  Calendar c=Calendar.getInstance(Rules.IST);c.clear();c.set(y,mo,d,h,mi,0);return c.getTimeInMillis();
 }
 public static void main(String[] a){
  TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
  // ---------------- original 2.3 checks (163) ----------------
  test(Rules.clock(0).equals("5:30 AM IST"));test(Rules.clock(66600000).equals("12:00 AM IST"));
  long mon=4*86400000L-19800000L;
  String plan="12345 08:00 10:00 Algebra\n7 23:00 01:00 Reading";
  test(Rules.study(plan,mon).equals("Reading"));test(Rules.study(plan,mon+3600000).isEmpty());
  test(Rules.study(plan,mon+8*3600000).equals("Algebra"));test(Rules.study(plan,mon+10*3600000).isEmpty());
  test(Rules.study(plan,mon+5*86400000+9*3600000).isEmpty());
  for(String s:new String[]{"8 11:00 13:00 X","1 11:65 13:00 X","1 11:00 11:00 X","1 09:00","1 24:00 00:00 X"}){
   try{Rules.study(s,mon);test(false);}catch(IllegalArgumentException ok){test(true);}
  }
  test(Rules.alarmDue(100,100));test(!Rules.alarmDue(0,100));test(!Rules.alarmDue(101,100));test(!Rules.alarmDue(100,60100));
  test(Rules.keyboard(1560,800));test(!Rules.keyboard(1560,1464));test(!Rules.keyboard(1560,0));
  for(int i=0;i<16;i++)test(Rules.priority((i&1)>0,(i&2)>0,(i&4)>0,(i&8)>0).equals(i%2==1?"Ring":i%4>=2?"Alarm":i%8>=4?"Peek":i>=8?"Study":""));
  for(String row:new String[]{"com.oppo.camera Camera","com.oppo.launcher Home","com.android.contacts Phone","com.android.mms Messages","com.android.chrome Browser","com.google.android.apps.maps Maps","com.coloros.alarmclock Clock","com.google.android.youtube Video","org.unknown Other","com.coloros.calculator Math","com.google.android.keep Notes","org.telegram.messenger Messages","com.android.vending Store","com.openai.chatgpt AI"}){String[] z=row.split(" ");test(Rules.category(z[0]).equals(z[1]));}
  for(int day=0;day<7;day++){
   long date=mon+86400000L*day;
   test(Rules.morning(date+449*60000)==0);
   test((Rules.morning(date+450*60000)>0)==(day<5));
   test((Rules.morning(date+539*60000)>0)==(day<5));
   test(Rules.morning(date+540*60000)==0);
  }
  test(Rules.pickNoRepeat(3,1,1)!=1);
  test(Rules.pickNoRepeat(1,0,0)==0);
  test(Rules.locationFresh(1000,601000));
  test(!Rules.locationFresh(1000,601001));
  test(!Rules.locationFresh(0,1000));
  test(Rules.idleKey("Home","think",1).equals("Still"));
  test(Rules.idleKey("Camera","peek",2).equals("Quiet"));
  test(Rules.idleKey("Home","peek",0).equals("Collection"));
  test(Rules.idleKey("Study","wink",0).equals("Focus"));
  test(Rules.idleKey("Notes","rest",1).equals("Focus"));
  test(Rules.idleKey("Other","nap",2).equals("Sleepy"));
  test(Rules.idleKey("Home","stand",2).equals("Stretch"));
  for(int old=0;old<8;old++)for(int n=0;n<8;n++)test(Rules.pickNoRepeat(8,old,n)!=old);
  int[] delays={1000,2000,4000,8000,16000,-1,-1};
  for(int i=0;i<delays.length;i++)test(Rules.retryDelay(i)==delays[i]);
  test(Rules.safeStudy(null,0).isEmpty());
  test(Rules.safeStudy("bad data",0).isEmpty());
  test(Rules.safeStudy("1234567 05:00 06:00 DSA",0).equals("DSA"));

  // ---------------- 2.4: verified package mappings ----------------
  test(Rules.category("com.android.fmradio").equals("Radio"));
  test(Rules.category("local.c2.perch").equals("Perch"));
  test(Rules.category("com.topjohnwu.magisk").equals("Root"));
  test(Rules.category("com.coloros.providers.downloads.ui").equals("Files"));
  test(Rules.category("com.coloros.flashlight").equals("Flashlight"));
  test(Rules.category("com.coloros.soundrecorder").equals("Recorder"));
  test(Rules.category("com.coloros.filemanager").equals("Files"));
  test(Rules.category("com.coloros.gallery3d").equals("Photos"));
  test(Rules.category(null).equals("Other"));
  test(Rules.category("com.android.settings").equals("Settings"));
  test(Rules.category("com.android.vending").equals("Store"));

  // ---------------- 2.4: pose table / pools ----------------
  test(Rules.ALL_POSES.length==41);
  Set<String> poseSet=new HashSet<String>();
  for(String p:Rules.ALL_POSES)poseSet.add(p);
  test(poseSet.size()==41);
  for(String p:Rules.ALL_POSES)test(Rules.isKnownPose(p));
  test(!Rules.isKnownPose("wow2"));test(!Rules.isKnownPose(null));
  test(Rules.isBodyPose("sit"));test(Rules.isBodyPose("facepalm"));test(!Rules.isBodyPose("blink"));
  test(!Rules.isBodyPose(null));
  test(Rules.isNight(ist(2026,Calendar.DECEMBER,23,23,0)));
  test(Rules.isNight(ist(2026,Calendar.DECEMBER,23,3,0)));
  test(!Rules.isNight(ist(2026,Calendar.DECEMBER,23,5,0)));
  test(!Rules.isNight(ist(2026,Calendar.DECEMBER,23,21,59)));
  test(Rules.isNight(ist(2026,Calendar.DECEMBER,23,22,0)));
  int poolEntries=0;
  for(String k:Rules.POOLS.keySet()){
   test(Rules.pool(k).length>0);
   for(String e:Rules.pool(k)){
    int c=e.lastIndexOf(':');
    test(c>0);
    String pose=e.substring(0,c);
    int wt=Integer.parseInt(e.substring(c+1));
    test(wt>0);
    test(Rules.isKnownPose(pose));
    test(!pose.equals("wow")); // wow is never in a candidate pool
    poolEntries++;
   }
  }
  test(poolEntries>250);
  test(Rules.pool("no-such-key")==Rules.pool("Other"));
  test(Rules.hasPool("cb:Camera>Photos"));test(Rules.hasPool("mood:cheerful"));

  // ---------------- 2.4: picker behaviour ----------------
  for(long seed=0;seed<40;seed++){
   Rules.Picker pk=new Rules.Picker(new Random(seed));
   long now=1000000;
   String prev="";
   for(int i=0;i<60;i++){
    String kind=i%2==0?"Home":"Camera";
    String mood=i%3==0?"playful":"cheerful";
    String p=pk.pick(kind,mood,now);
    test(Rules.isKnownPose(p));
    test(!p.equals("wow"));
    if(i>0)test(!p.equals(prev)); // consecutive-pose ban
    pk.record(p,now);
    prev=p;now+=5000+i*137;
   }
   test(pk.recentCount(prev)>=1);
   test(pk.hist.size()<=Rules.Picker.HIST);
  }
  // single-option map must still return its only option (ban never starves)
  Rules.Picker one=new Rules.Picker(new Random(7));
  LinkedHashMap<String,Integer> w1=new LinkedHashMap<String,Integer>();w1.put("blink",Integer.valueOf(1));
  test(one.choose(w1,0).equals("blink"));
  one.record("blink",0);
  test(one.choose(w1,1000).equals("blink"));
  // cooldown + consecutive ban: after blink, a blink+wink map must yield wink
  LinkedHashMap<String,Integer> w2=new LinkedHashMap<String,Integer>();w2.put("blink",Integer.valueOf(5));w2.put("wink",Integer.valueOf(1));
  test(one.choose(w2,1000).equals("wink"));
  // wow is filtered even if somehow passed in
  LinkedHashMap<String,Integer> w3=new LinkedHashMap<String,Integer>();w3.put("wow",Integer.valueOf(100));w3.put("laugh",Integer.valueOf(1));
  test(one.choose(w3,2000).equals("laugh"));
  // recency penalty: 4 recent winks crush wink weight below peek
  Rules.Picker pen=new Rules.Picker(new Random(1));
  for(int i=0;i<4;i++)pen.record("wink",i);
  pen.record("laugh",4);
  LinkedHashMap<String,Integer> w4=new LinkedHashMap<String,Integer>();w4.put("wink",Integer.valueOf(10));w4.put("laugh",Integer.valueOf(10));w4.put("peek",Integer.valueOf(1));
  for(int i=0;i<20;i++)test(pen.choose(w4,100000).equals("peek"));
  // variation over many idle picks (no single pose dominates)
  Rules.Picker dist=new Rules.Picker(new Random(42));
  HashMap<String,Integer> freq=new HashMap<String,Integer>();
  long t=5000000;
  for(int i=0;i<1500;i++){
   String p=dist.pick("Home","cheerful",t);
   test(!p.equals("wow"));
   dist.record(p,t);
   Integer f=freq.get(p);freq.put(p,Integer.valueOf(f==null?1:f.intValue()+1));
   t+=12000;
  }
  int top=0;for(int v:freq.values())if(v>top)top=v;
  test(freq.size()>=6);
  test(top<1500*35/100);
  // fresh picker has empty history, reset clears
  dist.reset();test(dist.hist.isEmpty());test(dist.last.isEmpty());test(!dist.usedRecently("wink"));

  // ---------------- 2.4: mood transitions ----------------
  test(Rules.mood(ist(2026,Calendar.DECEMBER,23,9,0),80,false,false,false,false).equals("cheerful"));
  test(Rules.mood(ist(2026,Calendar.DECEMBER,23,14,0),80,false,false,false,false).equals("curious"));
  test(Rules.mood(ist(2026,Calendar.DECEMBER,23,19,0),80,false,false,false,false).equals("playful"));
  test(Rules.mood(ist(2026,Calendar.DECEMBER,23,23,0),80,false,false,false,false).equals("sleepy"));
  test(Rules.mood(ist(2026,Calendar.DECEMBER,23,4,0),80,false,false,false,false).equals("sleepy"));
  test(Rules.mood(ist(2026,Calendar.DECEMBER,23,5,0),80,false,false,false,false).equals("cheerful"));
  test(Rules.mood(ist(2026,Calendar.DECEMBER,23,9,0),12,false,false,false,false).equals("tired"));
  test(Rules.mood(ist(2026,Calendar.DECEMBER,23,9,0),12,true,false,false,false).equals("relaxed"));
  test(Rules.mood(ist(2026,Calendar.DECEMBER,23,9,0),80,true,false,false,false).equals("relaxed"));
  test(Rules.mood(ist(2026,Calendar.DECEMBER,23,9,0),80,false,true,false,false).equals("energetic"));
  test(Rules.mood(ist(2026,Calendar.DECEMBER,23,9,0),80,false,false,false,true).equals("supportive"));
  test(Rules.mood(ist(2026,Calendar.DECEMBER,23,9,0),80,false,false,true,true).equals("confused"));
  test(Rules.mood(ist(2026,Calendar.DECEMBER,23,9,0),80,true,true,false,false).equals("relaxed"));

  // ---------------- 2.4: system-event pure helpers ----------------
  test(Rules.brightnessEvent(100,100,false).isEmpty());
  test(Rules.brightnessEvent(100,105,false).isEmpty());
  test(Rules.brightnessEvent(100,110,false).equals("Brightness increase"));
  test(Rules.brightnessEvent(110,95,false).equals("Brightness decrease"));
  test(Rules.brightnessEvent(100,200,true).isEmpty()); // auto-brightness suppressed
  test(Rules.brightnessEvent(-1,200,false).isEmpty());
  test(Rules.brightnessEvent(100,300,false).isEmpty());
  test(Rules.volumeEvent(7,7,15).isEmpty());
  test(Rules.volumeEvent(7,8,15).equals("Volume increase"));
  test(Rules.volumeEvent(7,6,15).equals("Volume decrease"));
  test(Rules.volumeEvent(7,9,15).equals("Volume increase"));
  test(Rules.volumeEvent(9,6,15).equals("Volume decrease"));
  test(Rules.volumeEvent(7,5,15).equals("Volume decrease"));
  test(Rules.volumeEvent(7,9,1).isEmpty());
  test(Rules.volumeEvent(-1,9,15).isEmpty());
  test(Rules.volumeEvent(7,16,15).isEmpty());
  test(Rules.batteryEvent(20,15,false).equals("Battery low"));
  test(Rules.batteryEvent(15,14,false).isEmpty());
  test(Rules.batteryEvent(90,100,true).equals("Full battery"));
  test(Rules.batteryEvent(90,100,false).isEmpty());
  test(Rules.batteryEvent(100,100,true).isEmpty());
  test(Rules.batteryEvent(-1,10,false).isEmpty());
  test(!Rules.allowWhileAirplane(true,"Wi-Fi off"));
  test(!Rules.allowWhileAirplane(true,"Bluetooth off"));
  test(!Rules.allowWhileAirplane(true,"Wi-Fi on"));
  test(!Rules.allowWhileAirplane(true,"Bluetooth on"));
  test(!Rules.allowWhileAirplane(true,"Mobile data"));
  test(Rules.allowWhileAirplane(true,"Airplane mode"));
  test(Rules.allowWhileAirplane(true,"Airplane off"));
  test(Rules.allowWhileAirplane(true,"Brightness increase"));
  test(Rules.allowWhileAirplane(false,"Wi-Fi off"));
  test(Rules.allowWhileAirplane(true,null));
  test(Rules.systemBlocked(true,false));test(Rules.systemBlocked(false,true));test(!Rules.systemBlocked(false,false));
  test(Rules.captionKey("Camera",true,true).equals("Camera#hi"));
  test(Rules.captionKey("Camera",false,true).equals("Camera"));
  test(Rules.captionKey("Camera",true,false).equals("Camera"));
  test(Rules.captionKey("",true,true).equals(""));
  test(Rules.resolveKey("Camera",true,true).equals("Camera"));
  test(Rules.resolveKey("Missing",false,true).equals("Other"));
  test(Rules.resolveKey("Missing",false,false).equals(""));
  test(Rules.resolveKey("",true,true).equals("Other"));
  test(Rules.ringSurprise(0));test(Rules.ringSurprise(9));test(!Rules.ringSurprise(10));test(!Rules.ringSurprise(-1));test(!Rules.ringSurprise(99));

  // ---------------- 2.4: context memory ----------------
  for(String[] pat:Rules.ContextMemory.PATTERNS){
   Rules.ContextMemory cm=new Rules.ContextMemory();
   long base=100000;
   for(int i=0;i<pat.length;i++)cm.record(pat[i],base+i*1000);
   String want="";for(int i=0;i<pat.length;i++){if(i>0)want+=">";want+=pat[i];}
   test(cm.detect(base+pat.length*1000).equals(want));
   test(cm.detect(base+pat.length*1000+1).isEmpty()); // consumed: fires once
   for(int i=0;i<pat.length;i++)cm.record(pat[i],base+20000+i*1000);
   test(cm.detect(base+30000).equals(want));
  }
  Rules.ContextMemory ttl=new Rules.ContextMemory();
  ttl.record("Camera",1000);
  test(ttl.detect(1000+600001).isEmpty()); // expired before payoff
  ttl.record("Camera",1000);ttl.record("Photos",1000+599999);
  test(ttl.detect(1000+600000).equals("Camera>Photos")); // inside TTL
  Rules.ContextMemory cap=new Rules.ContextMemory();
  for(int i=0;i<12;i++)cap.record("X"+i,i*100);
  test(cap.size(2000)==Rules.ContextMemory.MAX);
  test(Rules.ContextMemory.MAX==8);
  Rules.ContextMemory rapid=new Rules.ContextMemory();
  rapid.recordSwitch("Camera",1000);rapid.recordSwitch("Notes",2000);rapid.recordSwitch("Math",3000);
  test(!rapid.rapid(3000));
  rapid.recordSwitch("Music",4000);
  test(rapid.rapid(4000));
  test(!rapid.rapid(24001)); // older than 20 s window
  rapid.noteRapid(1000);
  test(!rapid.rapidCooled(30999));
  test(rapid.rapidCooled(31000));
  rapid.clear();test(rapid.size(31000)==0);test(!rapid.rapid(31000));
  // callbacks don't fire on wrong adjacency
  Rules.ContextMemory wrong=new Rules.ContextMemory();
  wrong.record("Camera",1);wrong.record("Notes",2);wrong.record("Photos",3);
  test(wrong.detect(4).isEmpty());
  // Bluetooth token recorded by system event bridges Settings -> Music
  Rules.ContextMemory bridge=new Rules.ContextMemory();
  bridge.recordSwitch("Settings",10);bridge.record("Bluetooth",20);bridge.recordSwitch("Music",30);
  test(bridge.detect(40).equals("Settings>Bluetooth>Music"));

  // ---------------- 2.4: single-slot event queue ----------------
  Rules.EventQueue q=new Rules.EventQueue(8000);
  q.offer("A",100,false);q.offer("B",200,false);
  test(q.has(300));test(q.take(300,false).equals("A"));test(q.take(400,false).isEmpty());
  q.offer("A",500,false);q.offer("B",600,true); // blocked clears
  test(!q.has(700));test(q.take(700,false).isEmpty());
  q.offer("A",100,false);test(q.take(8101,false).isEmpty()); // expired
  q.offer("A",100,false);test(q.take(500,true).isEmpty()); // dropped during call/alarm
  test(!q.has(600));
  q.offer("",100,false);test(!q.has(100));
  q.offer("B",900,false);q.offer("C",950,false);test(q.take(1000,false).equals("B"));

  // ---------------- 2.4: legacy engine safety ----------------
  Rules.ExpressionEngine.resetHistory();
  Random legacy=new Random(3);
  for(int i=0;i<2000;i++){
   String p=Rules.ExpressionEngine.pickPose(i%2==0?"Home":null,legacy);
   test(!p.equals("wow"));
   test(Rules.ExpressionEngine.maybeReserveSurprise("First unlock",legacy)==null);
   test(Rules.ExpressionEngine.maybeReserveSurprise("Brightness increase",legacy)==null);
   Rules.ExpressionEngine.record(p);
  }
  // ---------------- 2.6: Seamless Mode pure helpers ----------------
  long baseDay=4*86400000L-19800000L; // Mon 00:00 IST
  test(Rules.envKey(baseDay+7*3600000L,false).equals("morning"));
  test(Rules.envKey(baseDay+14*3600000L,false).equals("day"));
  test(Rules.envKey(baseDay+18*3600000L,false).equals("evening"));
  test(Rules.envKey(baseDay+22*3600000L,false).equals("night"));
  test(Rules.envKey(baseDay+2*3600000L,false).equals("night"));
  test(Rules.envKey(baseDay+14*3600000L,true).equals("study"));
  test(!Rules.seamlessDark(baseDay+12*3600000L,true));
  test(Rules.seamlessDark(baseDay+21*3600000L,true));
  test(Rules.seamlessDark(baseDay+4*3600000L,true));
  test(!Rules.seamlessDark(baseDay+22*3600000L,false));
  test(Rules.homePose(null).equals("idle"));
  test(Rules.homePose("blink").equals("blink"));
  test(Rules.homePose("cheer").equals("wave"));
  test(Rules.homePose("wink").equals("wink"));
  test(Rules.homePose("doze").equals("nap"));
  test(Rules.homePose("stand").equals("stand"));
  test(Rules.homePose("sideeye").equals("think"));
  test(Rules.homePose("laugh").equals("happy"));
  test(Rules.homePose("angry").equals("idle"));
  test(Rules.shouldJumpDown(0));
  test(!Rules.shouldJumpDown(1));
  test(!Rules.shouldJumpDown(2));
  test(Rules.shouldJumpDown(3));
  test(Rules.easeOutBack(0f)==0f);
  test(Rules.easeOutBack(1f)==1f);
  test(Rules.easeOutBack(0.75f)>0.99f);
  test(Rules.easeOutCubic(0f)==0f);
  test(Rules.easeOutCubic(1f)==1f);
  test(Rules.drawerDim(0.5f,0f,0f)==0f);
  test(Rules.drawerDim(0f,0.5f,0f)==0f);
  test(Rules.drawerDim(0f,0.5f,1f)==0f);
  test(Rules.drawerDim(0.5f,0.5f,0.5f)==0f);
  test(Rules.drawerDim(0.5f,1.0f,0.5f)>0.5f);
  for(String e:new String[]{"morning","day","evening","study","study_night","night"})test(Rules.envPalette(e).length==5);
  test(Math.abs(Rules.quadBezier(0f,50f,100f,0f)-0f)<0.001f);
  test(Math.abs(Rules.quadBezier(0f,50f,100f,1f)-100f)<0.001f);
  test(Rules.quadBezier(0f,100f,0f,0.5f)==50f);
  test(Rules.safeLockGreeting(baseDay+8*3600000L).contains("morning"));
  test(Rules.safeLockGreeting(baseDay+14*3600000L).contains("Hi"));
  test(Rules.safeLockGreeting(baseDay+19*3600000L).contains("evening"));
  test(Rules.safeLockGreeting(baseDay+23*3600000L).contains("night"));
  test(Rules.lerpColor(0xff000000,0xffffffff,0f)==0xff000000);
  test(Rules.lerpColor(0xff000000,0xffffffff,1f)==0xffffffff);
  test(Rules.lerpColor(0xff000000,0xffffffff,0.5f)==0xff7f7f7f);

  // ---------------- 3.0: Spring physics ----------------
  Rules.Spring sc=new Rules.Spring(0.4f,1.0f);
  sc.snap(0f);sc.setTarget(100f);
  float prevV=0f;
  for(int i=0;i<120;i++){
   float v=sc.step(1f/60f);
   test(v>=prevV-0.01f); // critically damped: monotonic approach, no overshoot
   test(v<=100.01f);
   prevV=v;
  }
  test(sc.isSettled(0.5f,1.0f));
  // Underdamped spring: smooth overshoot then settles cleanly
  Rules.Spring su=new Rules.Spring(0.4f,0.72f);
  su.snap(0f);su.setTarget(100f);
  float maxV=0f;
  for(int i=0;i<180;i++){float v=su.step(1f/60f);if(v>maxV)maxV=v;}
  test(maxV>100.5f&&maxV<120f);
  test(su.isSettled(0.5f,1.0f));
  // Overdamped spring + huge dt clamp stability
  Rules.Spring so=new Rules.Spring(0.4f,1.4f);
  so.snap(0f);so.setTarget(100f);
  float bigStep=so.step(5.0f); // clamped to 0.05s
  test(bigStep>0f&&bigStep<60f);
  for(int i=0;i<240;i++)so.step(1f/60f);
  test(so.isSettled(0.5f,1.0f));

  // ---------------- 3.0: StripSlot geometry ----------------
  Rules.StripSlot slot=new Rules.StripSlot();
  slot.compute(720,200,98,4,100);
  test(Math.abs(slot.size-196f)<0.01f);
  test(Math.abs(slot.cx-118.96f)<0.1f);
  test(Math.abs(slot.cy-102f)<0.01f);
  slot.compute(720,200,60,100,0);
  test(Math.abs(slot.size-120f)<0.01f);
  test(Math.abs(slot.cx-660f)<0.01f);
  test(Math.abs(slot.cy-60f)<0.01f);

  // ---------------- 3.0: Interruptible FlightController ----------------
  Rules.FlightController fc=new Rules.FlightController();
  fc.snapHome(360f,900f,870f);
  test(!fc.active);
  fc.startToStrip(360f,900f,870f,119f,102f,196f);
  test(fc.active&&fc.toStrip);
  for(int i=0;i<10;i++)fc.step(1f/60f);
  float midY=fc.y.value,midSize=fc.size.value;
  test(midY<900f&&midY>102f);
  test(midSize<870f&&midSize>196f);
  // Reverse mid-flight! No teleport: value stays continuous at exact mid-flight point
  fc.startToHome(119f,102f,196f,360f,900f,870f);
  test(Math.abs(fc.y.value-midY)<0.01f);
  test(Math.abs(fc.size.value-midSize)<0.01f);
  for(int i=0;i<180;i++)fc.step(1f/60f);
  test(!fc.active);
  test(Math.abs(fc.y.value-900f)<2f&&Math.abs(fc.size.value-870f)<2f);
  // Fly all the way to strip and settle
  fc.startToStrip(360f,900f,870f,119f,102f,196f);
  for(int i=0;i<180;i++)fc.step(1f/60f);
  test(!fc.active&&fc.toStrip);
  test(Math.abs(fc.x.value-119f)<2f&&Math.abs(fc.y.value-102f)<2f&&Math.abs(fc.stripAlpha.value-1f)<0.02f);
  // Drawer hover lifts and shrinks slightly without showing strip
  fc.snapHome(360f,900f,870f);
  fc.startDrawerHover(360f,900f,870f);
  for(int i=0;i<120;i++)fc.step(1f/60f);
  test(fc.y.value<850f&&fc.size.value<780f&&fc.stripAlpha.value<0.02f);

  // ---------------- 3.0: Lockscreen InertiaYaw ----------------
  Rules.InertiaYaw iy=new Rules.InertiaYaw();
  iy.beginDrag(360f,900f,1000L);
  iy.moveDrag(540f,860f,720f,1560f,1040L);
  test(iy.yawRad>1.0f);
  test(iy.yawVel>2.0f);
  test(!iy.endDrag(540f,860f,1060L)); // drag, not tap
  float releaseYaw=iy.yawRad;
  float lastVel=iy.yawVel;
  for(int i=0;i<120;i++)iy.step(1f/60f);
  test(Math.abs(iy.yawVel)<Math.abs(lastVel));
  test(Math.abs(iy.yawVel)<0.1f); // coasts smoothly to rest
  test(iy.yawRad!=releaseYaw); // actually rotated during inertia coast
  test(Math.abs(iy.pitch.value)<0.02f); // pitch sprung back to neutral
  // Clean tap detection
  iy.beginDrag(300f,900f,2000L);
  test(iy.endDrag(305f,906f,2120L));
  // Too slow tap -> not a tap
  iy.beginDrag(300f,900f,3000L);
  test(!iy.endDrag(302f,902f,3400L));
  // Angle wrapping stays in [-PI, PI]
  iy.beginDrag(0f,900f,4000L);
  for(int i=1;i<=10;i++)iy.moveDrag(i*300f,900f,720f,1560f,4000L+i*20L);
  test(iy.yawRad>=-Math.PI&&iy.yawRad<=Math.PI);

  // ---------------- 3.0: TransitionMachine ----------------
  Rules.TransitionMachine tm=new Rules.TransitionMachine();
  test(tm.state==Rules.PerchState.SUSPENDED);
  tm.onWallVisibilityChanged(true);
  test(tm.syncPowerAndLock(true,false,true)==Rules.PerchState.HOME);
  test(Rules.TransitionMachine.pollIntervalMs(tm.state)==150L);
  // Swipe up into drawer -> DRAWER
  test(tm.onForegroundEvent("com.oppo.launcher","com.oppo.launcher.AllAppsActivity"));
  test(tm.state==Rules.PerchState.DRAWER);
  // Launch app directly from drawer -> FLY_TO_STRIP -> settle -> STRIP
  test(tm.onForegroundEvent("com.android.settings","com.android.settings.Settings"));
  test(tm.state==Rules.PerchState.FLY_TO_STRIP);
  test(tm.onFlightSettled()==Rules.PerchState.STRIP);
  test(Rules.TransitionMachine.pollIntervalMs(tm.state)==220L);
  // Return Home via instant wallpaper visibility callback -> FLY_TO_HOME -> HOME
  test(tm.onWallVisibilityChanged(true)==Rules.PerchState.FLY_TO_HOME);
  tm.onHomeReturnedFromWall();
  test(tm.onFlightSettled()==Rules.PerchState.HOME);
  // Reopen the SAME app (Settings) right after Home -> MUST fly again (fixes v2.7 bug!)
  test(tm.onForegroundEvent("com.android.settings","com.android.settings.Settings"));
  test(tm.state==Rules.PerchState.FLY_TO_STRIP);
  // SystemUI transient overlay must NOT disturb flight/strip
  test(!tm.onForegroundEvent("com.android.systemui","com.android.systemui.StatusBar"));
  test(tm.state==Rules.PerchState.FLY_TO_STRIP);
  // Wall hidden while on HOME fires FLY_TO_STRIP instantaneously (even before UsageEvents!)
  tm.onWallVisibilityChanged(true);tm.onFlightSettled();tm.onHomeReturnedFromWall();
  test(tm.state==Rules.PerchState.HOME);
  test(tm.onWallVisibilityChanged(false)==Rules.PerchState.FLY_TO_STRIP);
  // Lockscreen & screen off halt polling (0% CPU)
  test(tm.syncPowerAndLock(true,true,true)==Rules.PerchState.LOCKSCREEN);
  test(!Rules.TransitionMachine.shouldPollFast(tm.state));
  test(tm.syncPowerAndLock(false,false,true)==Rules.PerchState.SUSPENDED);
  test(Rules.TransitionMachine.pollIntervalMs(tm.state)==0L);
  // Unlock directly into an app (!wallVisible) -> FLY_TO_STRIP
  tm.onWallVisibilityChanged(false);
  test(tm.syncPowerAndLock(true,false,true)==Rules.PerchState.FLY_TO_STRIP);
  // Unlock directly to Home (wallVisible) -> HOME
  tm.syncPowerAndLock(true,true,true);
  tm.onWallVisibilityChanged(true);
  test(tm.syncPowerAndLock(true,false,true)==Rules.PerchState.HOME);

  // ---------------- 3.1: ColorOS 6 pre-app drawer transitions ----------------
  Rules.TransitionMachine dm=new Rules.TransitionMachine();
  dm.onWallVisibilityChanged(true);
  test(dm.syncPowerAndLock(true,false,true)==Rules.PerchState.HOME);
  // Flow 1: Home -> Drawer open (val==0, BEFORE any app tap) -> FLY_TO_STRIP -> STRIP -> App (no replay) -> Home
  test(dm.onDrawerVisibilityChanged(true)==Rules.PerchState.FLY_TO_STRIP);
  test(dm.drawerOpen);
  test(dm.onFlightSettled()==Rules.PerchState.STRIP);
  test(dm.onForegroundEvent("com.coloros.calculator","com.android.calculator2.Calculator"));
  test(dm.state==Rules.PerchState.STRIP); // already in strip: no duplicate fly!
  test(dm.onWallVisibilityChanged(false)==Rules.PerchState.STRIP);
  test(dm.onWallVisibilityChanged(true)==Rules.PerchState.FLY_TO_HOME);
  test(dm.onDrawerVisibilityChanged(false)==Rules.PerchState.FLY_TO_HOME);
  test(!dm.drawerOpen);
  test(dm.onFlightSettled()==Rules.PerchState.HOME);
  // Flow 2: Home -> Drawer open -> Close back to Home (swipe down / BACK / HOME)
  test(dm.onDrawerVisibilityChanged(true)==Rules.PerchState.FLY_TO_STRIP);
  test(dm.onFlightSettled()==Rules.PerchState.STRIP);
  test(dm.onDrawerVisibilityChanged(false)==Rules.PerchState.FLY_TO_HOME);
  test(dm.onFlightSettled()==Rules.PerchState.HOME);
  // Flow 3: Drawer open -> Screen off -> Wake on Home (drawer closed)
  test(dm.onDrawerVisibilityChanged(true)==Rules.PerchState.FLY_TO_STRIP);
  test(dm.syncPowerAndLock(false,false,true)==Rules.PerchState.SUSPENDED);
  test(!dm.drawerOpen);
  dm.onWallVisibilityChanged(true);
  test(dm.syncPowerAndLock(true,false,true)==Rules.PerchState.HOME);
  // Flow 4: Screen off / locked ignores drawer updates
  test(dm.syncPowerAndLock(true,true,true)==Rules.PerchState.LOCKSCREEN);
  test(dm.onDrawerVisibilityChanged(true)==Rules.PerchState.LOCKSCREEN);
  test(!dm.drawerOpen);
  // ---------------- 2.6: volume/Bluetooth constants, torch callback state ----------------
  test(Rules.VOLUME_COOLDOWN_MS==6000L);
  test(Rules.BT_COOLDOWN_MS==6000L);
  test(Rules.APP_COOLDOWN_MS==4000L);
  test(Rules.PENDING_APP_TTL==15000L);
  test(Rules.bluetoothEvent(false,false,true).isEmpty());
  test(Rules.bluetoothEvent(true,false,false).isEmpty());
  test(Rules.bluetoothEvent(true,false,true).equals("Bluetooth on"));
  test(Rules.bluetoothEvent(true,true,false).equals("Bluetooth off"));
  Rules.TorchState ts=new Rules.TorchState();
  test(ts.update("0",false,100,1100).isEmpty());
  test(ts.update("0",true,200,1100).isEmpty());
  test(ts.update("0",true,1500,1100).isEmpty());
  test(ts.update("0",false,2000,1100).equals("Flashlight off"));
  test(ts.update("0",false,2100,1100).isEmpty());
  test(ts.update("0",true,3000,1100).equals("Flashlight on"));
  test(ts.update("1",true,3100,1100).isEmpty());
  test(ts.update("0",false,3200,1100).isEmpty());
  test(ts.update("1",false,3300,1100).equals("Flashlight off"));
  test(ts.update("",true,3400,1100).isEmpty());
  test(ts.update(null,true,3500,1100).isEmpty());
  Rules.TorchState ts2=new Rules.TorchState();
  test(ts2.update("0",false,100,1000).isEmpty());
  test(ts2.update("0",false,1000,1000).isEmpty());
  test(ts2.update("0",true,1001,1000).equals("Flashlight on"));
  test(ts2.update("0",false,1200,1000).equals("Flashlight off"));
  test(ts2.update("1",false,1300,1000).isEmpty());

  // ---------------- 2.6: app label + manifest description classifier ----------------
  test(Rules.classifyText(null).isEmpty());
  test(Rules.classifyText("   ").isEmpty());
  test(Rules.categoryFor(null,null,null).equals("Other"));
  test(Rules.categoryFor("com.example.pocket","Pocket","").equals("Other"));
  test(Rules.categoryFor("com.example.pocket","Daily Notes","").equals("Notes"));
  test(Rules.categoryFor("com.example.pocket","Reminder","").equals("Notes"));
  test(Rules.categoryFor("com.example.pocket","Notebook","").equals("Notes"));
  test(Rules.categoryFor("com.example.pocket","Calculator Plus","").equals("Math"));
  test(Rules.categoryFor("com.example.pocket","Sound Recorder","").equals("Recorder"));
  test(Rules.categoryFor("com.example.pocket","Pocket Gallery","").equals("Photos"));
  test(Rules.categoryFor("com.example.pocket","Torch","").equals("Flashlight"));
  test(Rules.categoryFor("com.example.pocket","Classic Puzzle","").equals("Games"));
  test(Rules.categoryFor("com.example.pocket","Restore Backup","").equals("Other"));
  test(Rules.categoryFor("com.example.pocket","Math Puzzle Game","").equals("Math"));
  test(Rules.categoryFor("com.example.pocket","Instagram","").equals("Social"));
  test(Rules.categoryFor("com.example.pocket","WhatsApp","").equals("Messages"));
  test(Rules.categoryFor("com.example.pocket","Google Pay","").equals("Finance"));
  test(Rules.categoryFor("com.example.pocket","PhonePe","").equals("Finance"));
  test(Rules.categoryFor("com.example.pocket","Play Store","").equals("Store"));
  test(Rules.categoryFor("com.example.pocket","Amazon","").equals("Store"));
  test(Rules.categoryFor("com.example.pocket","Photo Editor","").equals("Photos"));
  test(Rules.categoryFor("com.example.pocket","Pocket","A simple app to track your gym workouts and fitness goals").equals("Health"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Order pizza and biryani from local restaurants").equals("Food"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Manage your budget, expenses and bank accounts").equals("Finance"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Daily forecast, rain radar and temperature").equals("Weather"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Read latest headlines and breaking news").equals("News"));
  test(Rules.categoryFor("com.example.pocket","Pocket","A fun puzzle game with 100 levels").equals("Games"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Connect with friends and share posts on social media").equals("Social"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Learn Python programming with interactive lessons").equals("Study"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Chatbot assistant powered by artificial intelligence").equals("AI"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Shop online for electronics and fashion").equals("Store"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Play your favourite songs and playlists").equals("Music"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Watch movies and web series online").equals("Video"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Turn-by-turn navigation and GPS maps").equals("Maps"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Send SMS and chat with friends").equals("Messages"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Email inbox and send messages").equals("Mail"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Dialer and contacts manager").equals("Phone"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Take notes, memos and checklists").equals("Notes"));
  test(Rules.categoryFor("com.example.pocket","Pocket","File manager and zip extractor").equals("Files"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Alarm clock, timer and stopwatch").equals("Clock"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Plan events with calendar and agenda").equals("Calendar"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Fast web browser").equals("Browser"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Voice search assistant").equals("Search"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Voice recorder for lectures").equals("Recorder"));
  test(Rules.categoryFor("com.example.pocket","Pocket","LED flashlight and torch").equals("Flashlight"));
  test(Rules.categoryFor("com.example.pocket","Pocket","A tiny widget").equals("Other"));
  test(Rules.categoryFor("com.example.pocket","Pocket","Contains ads and in-app purchases").equals("Other"));
  test(Rules.categoryFor("com.coloros.soundrecorder","Calculator","").equals("Recorder"));
  test(Rules.categoryFor("com.coloros.calculator","Pocket","").equals("Math"));
  test(Rules.categoryFor("com.google.android.apps.photos","Pocket","").equals("Photos"));

  // ---------------- 2.6: photo count buckets ----------------
  test(Rules.photoBucket(-1).isEmpty());
  test(Rules.photoBucket(0).equals("0"));
  test(Rules.photoBucket(1).equals("1"));
  test(Rules.photoBucket(2).equals("few"));
  test(Rules.photoBucket(50).equals("few"));
  test(Rules.photoBucket(51).equals("many"));
  test(Rules.photoBucket(500).equals("many"));
  test(Rules.photoBucket(501).equals("tons"));
  test(Rules.photoKey(-1).equals("Photos"));
  test(Rules.photoKey(0).equals("Photos:0"));
  test(Rules.photoKey(1).equals("Photos:1"));
  test(Rules.photoKey(50).equals("Photos:few"));
  test(Rules.photoKey(51).equals("Photos:many"));
  test(Rules.photoKey(501).equals("Photos:tons"));
  test(Rules.hasPool("Photos:0")&&Rules.hasPool("Photos:tons")&&Rules.hasPool("Flashlight on")&&Rules.hasPool("Games"));
  test(Rules.clock(0).equals(Rules.clock(0)));
  test(Rules.clock(0).equals("5:30 AM IST"));
  test(Rules.safeLockGreeting(0).equals("Good morning, Friend!"));
  test(Rules.safeLockGreeting(59400000L).equals("Sweet night, Friend!"));
  test(Rules.safeLockGreeting(59400000L, "Aria").equals("Sweet night, Aria!"));
  test(Rules.safeLockGreeting(59400000L, "  ").equals("Sweet night, Friend!"));
  test(Rules.safeLockGreeting(59400000L, "A\nB").equals("Sweet night, AB!"));
  test(Rules.displayNameOr("").equals("Friend"));
  test(Rules.displayNameOr("  Meera ").equals("Meera"));
  Rules.TransitionMachine lm=new Rules.TransitionMachine();
  lm.onWallVisibilityChanged(true);
  lm.syncPowerAndLock(true,false,true);
  test(lm.onFlightSettled()==Rules.PerchState.HOME);
  test(lm.onDrawerVisibilityChanged(true)==Rules.PerchState.FLY_TO_STRIP);
  test(lm.onFlightSettled()==Rules.PerchState.STRIP);
  test(lm.onDrawerVisibilityChanged(false)==Rules.PerchState.FLY_TO_HOME);
  test(lm.onFlightSettled()==Rules.PerchState.HOME);

  // ---------------- 3.2: social / typing / threat helpers ----------------
  test(Rules.hasPool("MsgWhatsApp")&&Rules.hasPool("MsgTelegram")&&Rules.hasPool("Msg")&&Rules.hasPool("Call"));
  test(Rules.hasPool("TypingTea")&&Rules.hasPool("TypingMath11")&&Rules.hasPool("TypingMath44")&&Rules.hasPool("TypingOops")&&Rules.hasPool("Typing"));
  test(Rules.hasPool("ThreatKill")&&Rules.hasPool("ThreatStorage")&&Rules.hasPool("ThreatStorageLow"));
  test(Rules.typingHint(null).isEmpty());
  test(Rules.typingHint("").isEmpty());
  test(Rules.typingHint("hello").isEmpty());
  test(Rules.typingHint("are you trying to say tea").equals("TypingTea"));
  test(Rules.typingHint("tea!").equals("TypingTea"));
  test(Rules.typingHint("te").equals("TypingTea"));
  test(Rules.typingHint("chai").equals("TypingTea"));
  test(Rules.typingHint("late").isEmpty());
  test(Rules.typingHint("1+1").equals("TypingMath11"));
  test(Rules.typingHint("1 + 1").equals("TypingMath11"));
  test(Rules.typingHint("so 4 + 4 =").equals("TypingMath44"));
  test(Rules.typingHint("2+2").equals("TypingMath22"));
  test(Rules.typingHint("3+3").equals("TypingMath33"));
  test(Rules.typingHint("22+2").equals("TypingMath22")); // suffix match, joke still lands
  test(Rules.typingHint("adn").equals("TypingOops"));
  test(Rules.typingHint("what is teh").equals("TypingOops"));
  test(Rules.typingHint("are you trying to say tea please continue with a very long sentence here").isEmpty());
  test(Rules.typingHint("line1\ntea").equals("TypingTea"));
  test(Rules.isSensitiveTypingPkg("com.hdfc.bank"));
  test(Rules.isSensitiveTypingPkg("com.paytm.pgsdk"));
  test(Rules.isSensitiveTypingPkg(""));
  test(!Rules.isSensitiveTypingPkg("com.whatsapp"));
  test(!Rules.isSensitiveTypingPkg("org.telegram.messenger"));
  // Notification classification (privacy: only kind + contact title; body is never passed)
  test(Rules.notificationKind("com.whatsapp","msg",0,false,false).equals("MsgWhatsApp"));
  test(Rules.notificationKind("com.whatsapp","",0,false,false).equals("MsgWhatsApp"));
  test(Rules.notificationKind("com.whatsapp.w4b","social",0,false,false).equals("MsgWhatsApp"));
  test(Rules.notificationKind("com.whatsapp","msg",0,true,false).isEmpty()); // ongoing sync/service
  test(Rules.notificationKind("com.whatsapp","msg",2,false,false).isEmpty()); // FLAG_ONGOING_EVENT
  test(Rules.notificationKind("com.whatsapp","msg",0x200,false,true).isEmpty()); // group summary
  test(Rules.notificationKind("com.whatsapp","progress",0,false,false).isEmpty()); // download progress
  test(Rules.notificationKind("org.telegram.messenger","msg",0,false,false).equals("MsgTelegram"));
  test(Rules.notificationKind("org.telegram.messenger.web","",0,false,false).equals("MsgTelegram"));
  test(Rules.notificationKind("com.android.contacts","call",0,true,false).equals("Call"));
  test(Rules.notificationKind("com.android.incallui","service",0,true,false).equals("Call"));
  test(Rules.notificationKind("com.android.phone","call",0,true,false).equals("Call"));
  test(Rules.notificationKind("com.android.contacts","msg",0,false,false).isEmpty());
  test(Rules.notificationKind("com.android.mms","msg",0,false,false).isEmpty());
  test(Rules.notificationKind("com.android.vending","",0,false,false).isEmpty());
  test(Rules.notificationKind("local.c2.perch","",0,false,false).isEmpty());
  test(Rules.notificationContact("Alice","ignored text","WhatsApp").equals("Alice"));
  test(Rules.notificationContact(null,"Bob","WhatsApp").equals("Bob"));
  test(Rules.notificationContact(null,"WhatsApp","WhatsApp").isEmpty());
  test(Rules.notificationContact(null,"Telegram","Telegram").isEmpty());
  test(Rules.notificationContact(null,null,"WhatsApp").isEmpty());
  test(Rules.notificationContact("Long group name",null,"WhatsApp").equals("Long group name"));
  test(!Rules.storageThreat(0L,0L,0L));
  test(!Rules.storageThreat(24L*1024*1024*1024,10L*1024*1024*1024,200L*1024*1024));
  test(Rules.storageThreat(24L*1024*1024*1024,1L*1024*1024*1024,200L*1024*1024)); // <6% free
  test(Rules.storageThreat(24L*1024*1024*1024,10L*1024*1024*1024,2L*1024*1024*1024)); // single app hog
  test(Rules.formatBytes(0L).equals("0 MB"));
  test(Rules.formatBytes(1536L*1024*1024).equals("1.5 GB"));
  test(Rules.formatBytes(100L*1024*1024).equals("100 MB"));
  // Spurious ColorOS Home foreground event while an app is launching must NOT fly back home
  Rules.TransitionMachine gm=new Rules.TransitionMachine();
  gm.onWallVisibilityChanged(true);
  gm.syncPowerAndLock(true,false,true);
  test(gm.state==Rules.PerchState.HOME);
  test(gm.onForegroundEvent("com.android.settings","com.android.settings.Settings"));
  test(gm.state==Rules.PerchState.FLY_TO_STRIP);
  gm.onWallVisibilityChanged(false);
  test(gm.state==Rules.PerchState.FLY_TO_STRIP);
  gm.onForegroundEvent("com.oppo.launcher","com.oppo.launcher.Launcher");
  test(gm.state==Rules.PerchState.FLY_TO_STRIP); // ignored while wall not visible
  test(gm.onFlightSettled()==Rules.PerchState.STRIP);
  // Once wall is visible again, a launcher Home event can return home
  gm.onWallVisibilityChanged(true);
  test(gm.state==Rules.PerchState.FLY_TO_HOME);
  // Home event while wall invisible, state STRIP
  Rules.TransitionMachine hm=new Rules.TransitionMachine();
  hm.onWallVisibilityChanged(true);
  hm.syncPowerAndLock(true,false,true);
  hm.onDrawerVisibilityChanged(true);
  hm.onFlightSettled();
  hm.onWallVisibilityChanged(false);
  test(hm.state==Rules.PerchState.STRIP);
  test(hm.onDrawerVisibilityChanged(false)==Rules.PerchState.STRIP); // wall not visible -> do not fly home

  // ---------------- 3.6: Ambient Home top band helpers ----------------
  test(Rules.dateShort(0).equals("Thu, Jan 1"));
  test(Rules.timeShort(0).equals("5:30"));
  test(Rules.amPm(0).equals("AM"));
  test(Rules.batteryBadge(84,true).equals("⚡ 84%"));
  test(Rules.batteryBadge(62,false).equals("62%"));
  test(Rules.batteryBadge(-1,true).equals("Charging"));
  test(Rules.batteryBadge(-1,false).isEmpty());
  test(Rules.batteryBadge(101,false).isEmpty());

  System.out.println(count+" checks passed");
 }
}

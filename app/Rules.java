package local.c2.perch;
import java.util.*;
import java.text.SimpleDateFormat;

final class Rules {
 static final TimeZone IST=TimeZone.getTimeZone("Asia/Kolkata");
 static final long VOLUME_COOLDOWN_MS=6000L;
 static final long BT_COOLDOWN_MS=6000L;
 static final long APP_COOLDOWN_MS=4000L;
 static final long PENDING_APP_TTL=15000L;
 static int retryDelay(int failed){
  return failed<0||failed>=5?-1:1000<<failed;
 }
 static String safeStudy(String plan,long at){
  if(plan==null)return "";
  try{return study(plan,at);}catch(IllegalArgumentException invalid){return "";}
 }
 static final ThreadLocal<SimpleDateFormat> CLOCK_FMT=new ThreadLocal<SimpleDateFormat>(){
  @Override protected SimpleDateFormat initialValue(){
   SimpleDateFormat f=new SimpleDateFormat("h:mm a 'IST'",Locale.US);f.setTimeZone(IST);return f;
  }
 };
 static final ThreadLocal<SimpleDateFormat> TIME_NUM_FMT=new ThreadLocal<SimpleDateFormat>(){
  @Override protected SimpleDateFormat initialValue(){
   SimpleDateFormat f=new SimpleDateFormat("h:mm",Locale.US);f.setTimeZone(IST);return f;
  }
 };
 static final ThreadLocal<SimpleDateFormat> AMPM_FMT=new ThreadLocal<SimpleDateFormat>(){
  @Override protected SimpleDateFormat initialValue(){
   SimpleDateFormat f=new SimpleDateFormat("a",Locale.US);f.setTimeZone(IST);return f;
  }
 };
 static final ThreadLocal<SimpleDateFormat> DATE_SHORT_FMT=new ThreadLocal<SimpleDateFormat>(){
  @Override protected SimpleDateFormat initialValue(){
   SimpleDateFormat f=new SimpleDateFormat("EEE, MMM d",Locale.US);f.setTimeZone(IST);return f;
  }
 };
 static String clock(long time){
  return CLOCK_FMT.get().format(new Date(time));
 }
 static String timeShort(long time){
  return TIME_NUM_FMT.get().format(new Date(time));
 }
 static String amPm(long time){
  return AMPM_FMT.get().format(new Date(time));
 }
 static String dateShort(long time){
  return DATE_SHORT_FMT.get().format(new Date(time));
 }
 static String batteryBadge(int pct,boolean plugged){
  if(pct<0||pct>100)return plugged?"Charging":"";
  return (plugged?"⚡ ":"")+pct+"%";
 }
 // -------- 3.2: Notification / typing / threat helpers (pure, JVM-testable) --------
 static final long STORAGE_APP_LIMIT=1536L*1024L*1024L; // 1.5 GB single-app hog
 static final long STORAGE_CACHE_LIMIT=512L*1024L*1024L; // 512 MB cache bloat
 static boolean storageThreat(long total,long free,long topBytes){
  if(total<=0L)return false;
  if(free>=0L&&free*100L<total*6L)return true;
  return topBytes>=STORAGE_APP_LIMIT;
 }
 static String formatBytes(long bytes){
  if(bytes<=0L)return "0 MB";
  if(bytes>=1024L*1024L*1024L)return String.format(Locale.US,"%.1f GB",bytes/(1024.0*1024.0*1024.0));
  long mb=Math.max(1L,bytes/(1024L*1024L));
  return mb+" MB";
 }
 // Local, RAM-only typing hints. Returns a pool key or "".
 // Never stores or logs the typed text; callers must already have skipped password fields.
 static String typingHint(String text){
  if(text==null)return "";
  String t=text.trim().toLowerCase(Locale.US);
  if(t.isEmpty()||t.length()>80)return "";
  StringBuilder sb=new StringBuilder(t.length());
  for(int i=0;i<t.length();i++){
   char c=t.charAt(i);
   sb.append((c=='\n'||c=='\r'||c=='\t')?' ':c);
  }
  String clean=sb.toString();
  int cut=clean.length();
  while(cut>0&&!Character.isLetterOrDigit(clean.charAt(cut-1))&&clean.charAt(cut-1)!='+')cut--;
  clean=clean.substring(0,cut);
  if(clean.isEmpty())return "";
  String compact=clean.replace(" ","");
  if(compact.endsWith("1+1"))return "TypingMath11";
  if(compact.endsWith("4+4"))return "TypingMath44";
  if(compact.endsWith("2+2"))return "TypingMath22";
  if(compact.endsWith("3+3"))return "TypingMath33";
  int sp=clean.lastIndexOf(' ');
  String last=sp<0?clean:clean.substring(sp+1);
  if(last.equals("tea")||last.equals("te")||last.equals("chai")){
   if(clean.length()<=40)return "TypingTea";
  }
  if(last.equals("teh")||last.equals("adn")||last.equals("taht")||last.equals("recieve")||last.equals("seperate")||last.equals("definately"))return "TypingOops";
  return "";
 }
 static boolean isSensitiveTypingPkg(String pkg){
  if(pkg==null||pkg.isEmpty())return true;
  String p=pkg.toLowerCase(Locale.US);
  String[] words={"bank","paytm","phonepe","gpay","paisa","cred","upi","bhim","wallet","hdfc","icici","axis","sbi","kotak","secure","password","keepass","bitwarden","authenticator"};
  for(String w:words)if(p.contains(w))return true;
  return false;
 }
 // Pure notification classification (mirrors Android Notification flags/categories) for JVM tests.
 // Returns "MsgWhatsApp", "MsgTelegram", "Call" or "" (ignored). Requires no Android runtime.
 static String notificationKind(String pkg,String category,int flags,boolean ongoing,boolean groupSummary){
  if(pkg==null||pkg.isEmpty())return "";
  if(groupSummary||(flags&0x200)!=0)return ""; // FLAG_GROUP_SUMMARY
  String p=pkg.toLowerCase(Locale.US);
  String cat=category==null?"":category;
  boolean wa=p.equals("com.whatsapp")||p.equals("com.whatsapp.w4b");
  boolean tg=p.equals("org.telegram.messenger")||p.equals("org.telegram.messenger.web")||p.equals("org.telegram.messenger.beta")||p.equals("org.telegram.plus")||p.equals("org.thunderdog.challegram");
  boolean callPkg=p.contains("dialer")||p.contains("incall")||p.contains("contacts")||p.equals("com.android.phone")||p.contains("telecom");
  boolean call=callPkg&&(cat.equals("call")||(p.contains("incallui")&&(cat.isEmpty()||cat.equals("service"))));
  if(call)return "Call";
  if(!wa&&!tg)return "";
  if(ongoing||(flags&2)!=0)return ""; // ongoing service/sync/"WhatsApp Web active" notifications
  if(!(cat.isEmpty()||cat.equals("msg")||cat.equals("social")||cat.equals("email")))return "";
  return wa?"MsgWhatsApp":"MsgTelegram";
 }
 // Uses only conversation/contact title, never message body. Falls back to "" when the title is just the app name.
 static String notificationContact(CharSequence conversationTitle,CharSequence title,String appLabel){
  CharSequence c=conversationTitle!=null&&conversationTitle.length()>0?conversationTitle:title;
  if(c==null)return "";
  String s=c.toString().trim();
  if(s.length()>64)s=s.substring(0,64);
  String l=s.toLowerCase(Locale.US);
  if(l.equals("whatsapp")||l.equals("telegram")||(appLabel!=null&&l.equals(appLabel.trim().toLowerCase(Locale.US))))return "";
  return s;
 }
 static String idleKey(String kind,String face,int roll){
  if(face.equals("nap")||face.equals("doze"))return "Sleepy";
  if(face.equals("stand"))return "Stretch";
  if(kind.equals("Study")||kind.equals("Notes"))return "Focus";
  if(roll==0)return "Collection";
  return kind.equals("Home")?"Still":"Quiet";
 }
 static String category(String pkg){
  if(pkg==null)return "Other";
  if(pkg.contains("pdf")||pkg.contains("adobe.reader")||pkg.contains("wps")||pkg.contains("foxit")||pkg.contains("xodo")||pkg.contains("ebook")||pkg.contains("kindle")||pkg.contains("moonreader")||pkg.equals("com.google.android.apps.docs"))return "PdfSleep";
  if(pkg.contains("amazon")||pkg.contains("flipkart")||pkg.contains("myntra")||pkg.contains("meesho")||pkg.contains("ajio"))return "Shopping";
  String[] patterns={"launcher","camera","note","keep","contacts","dialer","mms","messag","whatsapp","telegram","maps","gallery","photos","alarm","clock","filemanager","recorder","settings","video","youtube","chrome","browser","gmail","android.gm","calculator","calendar","music","spotify","classroom","docs","reader","vending","instagram","chatgpt","gemini","bard","googlequicksearchbox"};
  String[] keys={"Home","Camera","Notes","Notes","Phone","Phone","Messages","Messages","Messages","Messages","Maps","Photos","Photos","Clock","Clock","Files","Recorder","Settings","Video","Video","Browser","Browser","Mail","Mail","Math","Calendar","Music","Music","Study","Study","Study","Store","Social","AI","AI","AI","Search"};
  for(int i=0;i<patterns.length;i++)if(pkg.contains(patterns[i]))return keys[i];
  // Additions verified against the packages actually installed on Friend's phone.
  if(pkg.equals("local.c2.perch"))return "Perch";
  if(pkg.contains("fmradio")||pkg.contains("fm_radio"))return "Radio";
  if(pkg.contains("magisk"))return "Root";
  if(pkg.contains("downloads")||pkg.contains("download"))return "Files";
  if(pkg.contains("flashlight")||pkg.contains("torch"))return "Flashlight";
  return "Other";
 }
 // ---------------------------------------------------------------------------
 // Hermes 2.6: app awareness from locally available metadata only (package
 // label + ApplicationInfo manifest description + package name).
 // ---------------------------------------------------------------------------
 static final String[][] APP_WORDS={
  {"Flashlight","flashlight","flashlights","torch","torches","lantern"},
  {"Recorder","recorder","recorders","recording","record","voice memo","voice recorder","sound record","audio record","dictaphone"},
  {"Camera","camera","cameras","selfie","selfies","gcam","beautycam"},
  {"Photos","photo","photos","photograph","photographs","photography","gallery","galleries","album","albums","picture","pictures","collage","wallpaper","wallpapers","image editor"},
  {"Math","calculator","calculators","calc","abacus","graphing","math","maths","mathematics","equation","equations","arithmetic"},
  {"Clock","clock","clocks","alarm","alarms","stopwatch","timer","timers"},
  {"Calendar","calendar","calendars","planner","agenda","schedule","schedules","timetable"},
  {"Notes","note","notes","notebook","notebooks","notepad","memo","memos","diary","journal","journaling","checklist","checklists","to do","todo","sticky note","sticky notes","reminder","reminders"},
  {"Files","file","files","file manager","file explorer","filemanager","file transfer","explorer","zip","unzip","archiver","cleaner","cleaners","antivirus","vpn"},
  {"Games","game","games","gaming","gamer","gamers","puzzle","puzzles","chess","ludo","sudoku","crossword","solitaire","arcade","racing","rpg","shooter","battle","quest","adventure","runner","minecraft","trivia","board game","board games"},
  {"Radio","radio","radios","fm","podcast","podcasts","tunein"},
  {"Music","music","musical","song","songs","spotify","playlist","playlists","mp3","audio","gaana","saavn","soundcloud","equalizer","lyrics"},
  {"Video","video","videos","movie","movies","youtube","netflix","streaming","stream","player","iptv","reels"},
  {"Mail","mail","mails","email","emails","inbox","outlook","gmail","airmail","protonmail"},
  {"AI","chatgpt","chat gpt","gpt","openai","gemini","chatbot","chatbots","ai chat","ai assistant","artificial intelligence","claude","copilot","perplexity","llm","midjourney"},
  {"Messages","message","messages","messaging","messenger","sms","mms","chat","chats","whatsapp","telegram","discord","slack","signal","snapchat","social chat"},
  {"Phone","dialer","phone","phones","contacts","contact","voicemail","truecaller"},
  {"Food","food","foods","recipe","recipes","cooking","restaurant","restaurants","delivery","zomato","swiggy","dominos","pizza","kitchen","meal","meals","grocery","groceries","bigbasket","blinkit","zepto","cafe","coffee","eats","order food"},
  {"Health","health","healthy","fitness","workout","workouts","exercise","exercises","gym","yoga","meditation","meditate","step counter","pedometer","calorie","calories","diet","nutrition","sleep tracker","heart rate","medical","doctor","hospital","medicine","period tracker","pregnancy","pharmacy","wellness","running","run tracker","mental health"},
  {"Study","study","learn","learning","course","courses","classroom","classes","education","educational","tutorial","tutorials","school","college","dictionary","translate","translator","vocabulary","flashcard","flashcards","quiz","quizzes","exam","exams","coding","programming","python","java","ebook","ebooks","e book","e books","reader","readers","reading","books","book","lecture","lectures","docs","document","documents","pdf","notes app"},
  {"Maps","map","maps","navigation","navigate","gps","directions","uber","ola","cab","travel","flight","flights","hotel","hotels","metro","transit"},
  {"Browser","browser","browsers","web browser","internet browser","chrome","firefox","opera","brave"},
  {"Search","search","searches","search engine","google app","voice search","assistant"},
  {"Store","play store","app store","store","stores","shopping","shop","shops","marketplace","amazon","flipkart","myntra","ajio","meesho","ebay","aliexpress","cart","checkout","deals","coupon","coupons","offers","buy"},
  {"Social","social","social media","social network","instagram","facebook","twitter","reddit","quora","followers","friends","posts","feed","community","dating","tinder","bumble"},
  {"Finance","bank","banks","banking","payment","payments","upi","wallet","wallets","finance","financial","money","budget","budgets","expense","expenses","tax","taxes","stock","stocks","trading","invest","investing","investment","mutual fund","loans","loan","insurance","credit card","paytm","phonepe","gpay","google pay","bhim","zerodha","groww","crypto","bitcoin"},
  {"Weather","weather","forecast","forecasts","temperature","rain","rainfall","climate","storm","storms","stormy","humidity","radar","sunrise","sunset","air quality"},
  {"News","news","newspaper","newspapers","headlines","headline","magazine","magazines","daily news","breaking news","editorial","journalism","inshorts"}
 };
 static boolean hasPrefix(Set<String> toks,String kw){
  for(String t:toks)if(t.startsWith(kw))return true;
  return false;
 }
 static String classifyText(String raw){
  if(raw==null)return "";
  String flat=raw.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+"," ").trim();
  if(flat.isEmpty())return "";
  HashSet<String> toks=new HashSet<String>();
  for(String tok:flat.split(" "))if(!tok.isEmpty())toks.add(tok);
  for(String[] row:APP_WORDS){
   for(int i=1;i<row.length;i++){
    String kw=row[i];
    if(kw.indexOf(' ')>=0){if(flat.contains(kw))return row[0];}
    else if(toks.contains(kw))return row[0];
    else if(kw.length()>=6&&hasPrefix(toks,kw))return row[0];
   }
  }
  return "";
 }
 static String categoryFor(String pkg,String label,String desc){
  String base=category(pkg);
  if(!base.equals("Other"))return base;
  String byName=classifyText((pkg==null?"":pkg)+" "+(label==null?"":label));
  if(!byName.isEmpty())return byName;
  String byDesc=classifyText(desc==null?"":desc);
  if(!byDesc.isEmpty())return byDesc;
  return "Other";
 }
 static String photoBucket(int count){
  if(count<0)return "";
  if(count==0)return "0";
  if(count==1)return "1";
  if(count<=50)return "few";
  if(count<=500)return "many";
  return "tons";
 }
 static String photoKey(int count){
  String b=photoBucket(count);
  return b.isEmpty()?"Photos":"Photos:"+b;
 }
 static int mins(String s){
  if(!s.matches("([01][0-9]|2[0-3]):[0-5][0-9]"))return -1;
  return Integer.parseInt(s.substring(0,2))*60+Integer.parseInt(s.substring(3));
 }
 // One line per session. Digits are Mon=1 through Sun=7.
 static String study(String plan,long time){
  Calendar c=Calendar.getInstance(IST);c.setTimeInMillis(time);
  int day=(c.get(Calendar.DAY_OF_WEEK)+5)%7+1, now=c.get(Calendar.HOUR_OF_DAY)*60+c.get(Calendar.MINUTE);
  String match="";
  for(String row:plan.split("\\n")){
   if(row.trim().isEmpty())continue;
   String[] s=row.trim().split("\\s+",4);
   if(s.length!=4||!s[0].matches("[1-7]{1,7}")||s[3].length()>40)throw new IllegalArgumentException();
   int a=mins(s[1]),b=mins(s[2]);
   if(a<0||b<0||a==b)throw new IllegalArgumentException();
   int d=b<a&&now<b?(day==1?7:day-1):day;
   if(s[0].contains(""+d)&&(a<b?now>=a&&now<b:now>=a||now<b)&&match.isEmpty())match=s[3];
  }
  return match;
 }
 static int morning(long time){
  Calendar c=Calendar.getInstance(IST);c.setTimeInMillis(time);
  int day=c.get(Calendar.DAY_OF_WEEK),m=c.get(Calendar.HOUR_OF_DAY)*60+c.get(Calendar.MINUTE);
  if(day==Calendar.SUNDAY||day==Calendar.SATURDAY||m<450||m>=540)return 0;
  return c.get(Calendar.YEAR)*1000+c.get(Calendar.DAY_OF_YEAR);
 }
 static boolean alarmDue(long at,long now){return at>0&&now>=at&&now-at<60000;}
 static boolean keyboard(int height,int bottom){return height>0&&bottom>0&&bottom<height*.78;}
 static String priority(boolean ring,boolean alarm,boolean peek,boolean study){
  return ring?"Ring":alarm?"Alarm":peek?"Peek":study?"Study":"";
 }
 static int pickNoRepeat(int len,int lastIdx,int candidate){
  if(len<=1)return 0;
  int idx=Math.floorMod(candidate,len);
  return idx==lastIdx?(idx+1)%len:idx;
 }
 static boolean locationFresh(long fixTimeMs,long nowMs){
  return fixTimeMs>0&&nowMs>=fixTimeMs&&(nowMs-fixTimeMs)<=600000L;
 }

 // ---------------------------------------------------------------------------
 // 2.4 pose set: 16 existing pre-rendered frames + 25 new frames rendered on PC
 // from shared/companion.vrm by hermes-work/render/hermes-poses.mjs.
 // Keep in sync with render/hermes-poses.mjs, audit/audit.py and assets/*.png.
 // ---------------------------------------------------------------------------
 static final String[] ALL_POSES={
  "idle","peek","wave","wave2","nap","blink","happy","wow","rest","stand","angry","sideeye","look","wink","think","doze",
  "blush","smug","squint","confused","shy","lookLeft","lookDown","yawn","pout","excited","laugh","nervous","listen",
  "proud","letdown","facepalm","wait","cover","count","read","type","point","cheer","dance","sit"
 };
 static final String[] BODY_POSES={"stand","wave","facepalm","point","cheer","dance","sit"};
 static boolean isKnownPose(String pose){
  if(pose==null)return false;
  for(String p:ALL_POSES)if(p.equals(pose))return true;
  return false;
 }
 static boolean isBodyPose(String pose){
  if(pose==null)return false;
  for(String p:BODY_POSES)if(p.equals(pose))return true;
  return false;
 }
 static boolean isNight(long timeMs){
  Calendar c=Calendar.getInstance(IST);c.setTimeInMillis(timeMs);
  int h=c.get(Calendar.HOUR_OF_DAY);
  return h>=22||h<5;
 }

 // ---------------------------------------------------------------------------
 // Pure helpers for the 2.4 system-event reactions (tested on the JVM).
 // ---------------------------------------------------------------------------
 static String brightnessEvent(int prev,int next,boolean auto){
  if(auto||prev<0||next<0||prev>255||next>255||Math.abs(next-prev)<10)return "";
  return next>prev?"Brightness increase":"Brightness decrease";
 }
 // One volume press moves the stream by a single step on ColorOS 6
 // (max 16), so any valid single-step change is a real user action.
 static String volumeEvent(int prev,int next,int max){
  if(prev<0||next<0||max<=1||prev>max||next>max||prev==next)return "";
  return next>prev?"Volume increase":"Volume decrease";
 }
 static String bluetoothEvent(boolean init,boolean prevOn,boolean nextOn){
  if(!init||prevOn==nextOn)return "";
  return nextOn?"Bluetooth on":"Bluetooth off";
 }
 static final class TorchState {
  final HashMap<String,Boolean> states=new HashMap<String,Boolean>();
  boolean on=false;
  String update(String id,boolean enabled,long now,long readyAt){
   if(id==null||id.isEmpty())return "";
   states.put(id,Boolean.valueOf(enabled));
   boolean any=false;
   for(Boolean b:states.values())if(b.booleanValue()){any=true;break;}
   if(now<readyAt){on=any;return "";}
   if(any==on)return "";
   on=any;
   return any?"Flashlight on":"Flashlight off";
  }
 }
 static String batteryEvent(int prev,int next,boolean charging){
  if(prev<0||next<0)return "";
  if(next<=15&&prev>15)return "Battery low";
  if(next>=100&&prev<100&&charging)return "Full battery";
  return "";
 }
 static boolean allowWhileAirplane(boolean airplaneOn,String event){
  if(!airplaneOn||event==null)return true;
  return !(event.equals("Bluetooth on")||event.equals("Bluetooth off")||event.equals("Wi-Fi on")||event.equals("Wi-Fi off")||event.equals("Mobile data"));
 }
 static boolean systemBlocked(boolean ringing,boolean alarm){return ringing||alarm;}
 static String captionKey(String key,boolean hinglish,boolean hasHi){
  if(key==null||key.isEmpty())return key;
  return hinglish&&hasHi?key+"#hi":key;
 }
 static String resolveKey(String key,boolean exists,boolean otherExists){
  if(key!=null&&!key.isEmpty()&&exists)return key;
  return otherExists?"Other":"";
 }
 static boolean ringSurprise(int roll){return roll>=0&&roll<10;}

 // Mood is a pure function of state + IST time. Mood biases pose pools (Picker)
 // and occasionally selects an idle caption line.
 static String mood(long timeMs,int battery,boolean charging,boolean headphones,boolean rapidSwitch,boolean study){
  if(rapidSwitch)return "confused";
  if(battery>=0&&battery<=15&&!charging)return "tired";
  if(charging)return "relaxed";
  if(headphones)return "energetic";
  if(study)return "supportive";
  Calendar c=Calendar.getInstance(IST);c.setTimeInMillis(timeMs);
  int h=c.get(Calendar.HOUR_OF_DAY);
  if(h>=5&&h<12)return "cheerful";
  if(h>=12&&h<17)return "curious";
  if(h>=17&&h<21)return "playful";
  return "sleepy";
 }

 // RAM-only, bounded context memory: last 8 category events, 10 minute TTL.
 // Never written to disk or preferences. Cleared on pause/screen-off/reboot.
 static final class ContextMemory {
  static final int MAX=8;
  static final long TTL=600000L;
  static final long RAPID_WINDOW=20000L;
  static final long RAPID_COOLDOWN=30000L;
  static final String[][] PATTERNS={
   {"Camera","Photos"},
   {"Settings","Bluetooth","Music"},
   {"Clock","Math"},
   {"Notes","Browser","Notes"},
   {"Charging","Camera"},
   {"Night","Video"},
   {"Study","Video"},
   {"Math","Notes"}
  };
  final ArrayDeque<String> log=new ArrayDeque<String>();
  final ArrayDeque<Long> times=new ArrayDeque<Long>();
  final ArrayList<Long> switches=new ArrayList<Long>();
  long lastRapid=0;
  void prune(long now){
   while(!times.isEmpty()&&now-times.peekFirst().longValue()>TTL){times.pollFirst();log.pollFirst();}
   while(!switches.isEmpty()&&now-switches.get(0).longValue()>RAPID_WINDOW)switches.remove(0);
  }
  void clear(){log.clear();times.clear();switches.clear();lastRapid=0;}
  int size(long now){prune(now);return log.size();}
  void record(String category,long now){
   if(category==null||category.isEmpty())return;
   prune(now);
   log.addLast(category);times.addLast(Long.valueOf(now));
   while(log.size()>MAX){log.pollFirst();times.pollFirst();}
  }
  void recordSwitch(String category,long now){
   record(category,now);
   switches.add(Long.valueOf(now));
  }
  // Returns "A>B" when the newest events match a known setup->payoff pattern
  // and consumes the matched suffix so the callback fires once.
  String detect(long now){
   prune(now);
   ArrayList<String> l=new ArrayList<String>(log);
   for(String[] p:PATTERNS){
    int n=p.length;
    if(l.size()<n)continue;
    boolean ok=true;
    for(int i=0;i<n;i++)if(!l.get(l.size()-n+i).equals(p[i])){ok=false;break;}
    if(ok){
     for(int i=0;i<n;i++){log.pollLast();times.pollLast();}
     StringBuilder sb=new StringBuilder();
     for(int i=0;i<n;i++){if(i>0)sb.append('>');sb.append(p[i]);}
     return sb.toString();
    }
   }
   return "";
  }
  boolean rapid(long now){
   prune(now);
   return switches.size()>=4;
  }
  void noteRapid(long now){lastRapid=now;}
  boolean rapidCooled(long now){return now-lastRapid>=RAPID_COOLDOWN;}
 }

 // Single-slot pending system-event queue. Events are dropped while a call or
 // alarm is active and expire after ttl so nothing stale fires afterwards.
 static final class EventQueue {
  String pending="";
  long at=0;
  final long ttl;
  EventQueue(long ttl){this.ttl=ttl;}
  void offer(String event,long now,boolean blocked){
   if(event==null||event.isEmpty())return;
   if(blocked){pending="";at=0;return;}
   if(pending.isEmpty()||now-at>ttl){pending=event;at=now;}
  }
  String take(long now,boolean blocked){
   if(pending.isEmpty())return "";
   if(blocked||now-at>ttl){pending="";at=0;return "";}
   String e=pending;pending="";at=0;return e;
  }
  void clear(){pending="";at=0;}
  boolean has(long now){return !pending.isEmpty()&&now-at<=ttl;}
 }

 // Candidate pools: "pose:weight" pairs. Pool key is a category, system event,
 // "mood:<name>" or "cb:<A>B..." (context callback). "wow" is deliberately
 // absent from every pool; only the explicit Ring surprise path can use it.
 static final HashMap<String,String[]> POOLS=new HashMap<String,String[]>();
 static void def(String key,String... entries){POOLS.put(key,entries);}
 static String[] pool(String key){
  if(key==null)key="Other";
  String[] p=POOLS.get(key);
  return p!=null?p:POOLS.get("Other");
 }
 static boolean hasPool(String key){return POOLS.containsKey(key);}
 static {
  def("Camera","wink:4","happy:3","smug:2","blush:2","peek:2","shy:1","point:1");
  def("Notes","think:4","read:3","lookDown:3","type:2","blink:1","proud:1");
  def("Phone","listen:4","wait:3","nervous:2","happy:2","sideeye:1");
  def("Messages","peek:3","think:3","blush:2","look:2","laugh:2","happy:2","smug:1");
  def("Maps","look:4","point:3","excited:2","think:2","cheer:1");
  def("Photos","blush:3","happy:3","smug:2","wink:2","shy:2");
  def("Clock","yawn:4","blink:3","doze:2","lookDown:2","wait:2");
  def("Files","read:4","think:3","lookDown:3","squint:2");
  def("Recorder","listen:4","proud:2","happy:2","nervous:1","blush:1");
  def("Settings","sideeye:4","think:3","squint:3","look:2","wait:1");
  def("Video","excited:4","laugh:3","happy:3","rest:2","cover:2","yawn:1");
  def("Home","idle:3","look:3","blink:2","think:2","wait:2","wave:1","happy:1");
  def("First unlock","happy:4","excited:3","wave:3","cheer:2","laugh:1");
  def("Morning","excited:3","happy:3","cheer:2","stand:1","laugh:1");
  def("Charging","rest:4","sit:3","listen:2","doze:2","yawn:2","blush:1");
  def("Unplugged","happy:3","excited:2","wave:2","point:1");
  def("Unplugged early","pout:3","letdown:2","sideeye:2","wait:2","squint:1");
  def("Other","think:3","look:3","peek:2","squint:2","lookLeft:2","lookDown:2","idle:2","listen:1");
  def("Ring","listen:4","wait:3","nervous:2","excited:1","squint:1");
  def("Alarm","yawn:4","doze:2","blink:2","stand:2","confused:1","happy:1");
  def("Peek","peek:3","wink:2","shy:2","look:2","blush:2","listen:1");
  def("Study","read:3","think:3","lookDown:3","proud:2","listen:2","count:2");
  def("Browser","look:3","read:3","think:3","squint:2","lookLeft:2");
  def("Mail","read:3","think:2","wait:2","lookDown:2");
  def("Math","count:4","think:4","squint:2","proud:1");
  def("Calendar","think:3","lookDown:2","count:2","wait:2");
  def("Music","dance:4","excited:3","laugh:3","cheer:2","happy:2","sit:1");
  def("Store","excited:3","look:3","think:2","squint:1");
  def("PdfSleep","nap:8","doze:2");
  def("Shopping","excited:4","smug:2","sideeye:2","cover:1");
  def("Doomscroll","sideeye:5","angry:3","pout:2");
  def("LowBattery","nap:5","letdown:4","yawn:2");
  def("Muted","pout:5","sideeye:4","angry:2");
  def("LateNightTyping","happy:4","wink:3","yawn:2");
  def("Social","peek:3","laugh:3","smug:2","sideeye:2","blush:2","excited:1");
  def("AI","think:3","squint:2","look:2","excited:2","proud:1");
  def("Search","think:3","look:3","squint:2","count:2","read:1");
  def("Night","think:3","read:2","yawn:2","lookDown:2","blink:1");
  def("Still","idle:3","blink:2","look:2","think:2","lookLeft:2","lookDown:1","sideeye:1","wait:1");
  def("Quiet","listen:3","blink:2","look:2","think:2","rest:2","sit:2","peek:1");
  def("Collection","count:3","proud:2","point:2","wink:2","look:2");
  def("Sleepy","yawn:4","doze:4","nap:3","blink:2","cover:2");
  def("Stretch","stand:4","cheer:2","wave:2","laugh:1");
  def("Focus","read:3","type:3","lookDown:3","think:2","blink:1");
  def("Radio","listen:4","happy:2","dance:2","look:2","sit:1");
  def("Perch","peek:3","blush:2","wave:2","happy:2","smug:2","shy:1","listen:1");
  def("Perch size up","cheer:3","excited:3","proud:2","stand:2","happy:1");
  def("Perch size down","shy:3","smug:2","blush:2","peek:2","cover:1");
  def("Perch move","lookLeft:3","look:3","dance:2","point:2","squint:1");
  def("Perch chatter off","shy:3","listen:2","cover:2","smug:2","blink:2");
  def("Pause","cover:2","nap:2","rest:2","wave:2","yawn:1","listen:1");
  def("Root","squint:3","smug:3","sideeye:2","think:2","cover:1");
  def("Brightness increase","squint:4","cover:3","angry:2","pout:2","sideeye:1");
  def("Brightness decrease","rest:4","listen:2","blink:2","yawn:2","smug:1");
  def("Bluetooth on","listen:3","excited:2","look:2","happy:2","smug:1");
  def("Bluetooth off","letdown:2","sideeye:2","wait:2","smug:1","blink:1");
  def("Wi-Fi on","excited:3","happy:3","cheer:2","look:2","laugh:1");
  def("Wi-Fi off","think:3","read:3","rest:2","lookDown:2","letdown:1");
  def("Airplane mode","look:3","excited:3","point:2","cheer:2","rest:2","wait:1");
  def("Airplane off","blink:3","look:2","happy:2","think:1");
  def("Flashlight","squint:3","look:2","peek:2","nervous:1","sideeye:1");
  def("Flashlight on","squint:2","look:3","peek:2","happy:2","wink:1");
  def("Flashlight off","blink:3","smug:2","rest:2","lookLeft:2","yawn:1");
  def("Photos:0","lookLeft:3","peek:2","shy:2","blush:2","think:2","happy:1");
  def("Photos:1","wink:3","happy:3","blush:2","proud:2","look:2","shy:1");
  def("Photos:few","happy:3","smug:2","blush:2","look:2","wink:2","proud:1");
  def("Photos:many","proud:3","excited:2","look:2","count:2","smug:2","laugh:1");
  def("Photos:tons","excited:4","laugh:3","proud:2","count:2","cheer:2","confused:1");
  def("Games","dance:3","excited:3","laugh:2","cheer:2","wink:2","smug:1");
  def("Health","stand:3","cheer:2","proud:2","happy:2","wave:1","listen:1");
  def("Food","happy:3","excited:2","laugh:2","smug:2","peek:2","rest:1");
  def("Finance","count:3","think:3","squint:2","sideeye:2","proud:2","nervous:1");
  def("Weather","look:3","peek:2","happy:2","yawn:2","nervous:1","rest:1");
  def("News","read:3","think:3","look:2","squint:2","sideeye:2","yawn:1");
  def("Volume increase","excited:3","dance:3","laugh:2","happy:2","wink:2");
  def("Volume decrease","listen:3","shy:2","rest:2","blink:2","wink:1");
  def("Silent mode","shy:3","cover:2","listen:2","blink:2","sideeye:1");
  def("Do not disturb","rest:3","read:2","listen:2","sit:2","blink:1");
  def("Screen rotation","confused:3","squint:2","look:2","laugh:2","wave:1");
  def("Battery low","letdown:3","yawn:3","doze:2","cover:2","nervous:1");
  def("Full battery","excited:3","proud:3","cheer:2","happy:2","laugh:1");
  def("Headphones connected","excited:3","dance:3","listen:2","happy:2","wink:1");
  def("Headphones removed","letdown:2","blink:2","look:2","think:2","yawn:1");
  def("Screenshot","wink:2","sideeye:2","shy:2","smug:1","peek:1");
  def("Mobile data","look:2","think:2","squint:2","sideeye:1");
  def("mood:cheerful","excited:4","happy:3","laugh:2","cheer:2","smug:1","blush:1");
  def("mood:curious","think:4","look:3","count:2","read:2","lookLeft:2");
  def("mood:playful","wink:4","smug:3","dance:2","laugh:2","peek:2","sideeye:1");
  def("mood:supportive","listen:3","proud:3","read:2","think:2","happy:2");
  def("mood:sleepy","yawn:4","doze:4","nap:3","blink:2","cover:2");
  def("mood:tired","letdown:4","yawn:3","doze:2","rest:2","think:1");
  def("mood:relaxed","rest:4","sit:3","listen:2","smug:2","laugh:1");
  def("mood:confused","confused:4","squint:3","think:2","wait:2","lookLeft:2");
  def("mood:energetic","excited:4","dance:3","cheer:3","laugh:2","point:2","happy:1");
  def("cb:Camera>Photos","wink:4","happy:3","smug:2","blush:2","shy:1");
  def("cb:Settings>Bluetooth>Music","dance:4","excited:3","listen:2","laugh:2","happy:1");
  def("cb:Clock>Math","count:4","think:3","squint:2","lookDown:2");
  def("cb:Notes>Browser>Notes","think:4","read:2","proud:2","lookDown:1");
  def("cb:Charging>Camera","wink:4","happy:3","smug:2","shy:1");
  def("cb:Night>Video","rest:3","excited:2","yawn:2","laugh:2","cover:1");
  def("cb:Study>Video","laugh:3","excited:2","rest:2","peek:2");
  def("cb:Math>Notes","type:3","think:2","proud:2","read:1");
  def("MsgWhatsApp","peek:3","happy:3","excited:2","laugh:2","smug:1","wink:1");
  def("MsgTelegram","peek:3","excited:2","look:2","laugh:2","happy:2","smug:1");
  def("Msg","peek:3","look:3","listen:2","happy:2","smug:1");
  def("Call","listen:4","nervous:2","happy:2","excited:2","wait:2");
  def("CallEnd","happy:2","listen:2","blink:2","rest:1");
  def("TypingTea","smug:3","wink:2","laugh:2","peek:2","squint:1");
  def("TypingMath11","smug:3","laugh:3","wink:2","count:2","proud:1");
  def("TypingMath44","smug:3","laugh:3","wink:2","count:2","proud:1");
  def("TypingMath22","smug:3","laugh:3","wink:2","count:2","proud:1");
  def("TypingMath33","smug:3","laugh:3","wink:2","count:2","proud:1");
  def("TypingOops","laugh:3","smug:2","wink:2","squint:1","peek:1");
  def("Typing","peek:3","type:3","lookDown:2","think:2","smug:1");
  def("ThreatKill","angry:4","nervous:3","squint:2","pout:2","sideeye:2");
  def("ThreatStorage","squint:3","sideeye:3","angry:2","point:2","think:2");
  def("ThreatStorageLow","nervous:3","squint:3","sideeye:2","pout:2","point:2");
 }

 // New contextual picker (2.4): rolling history of 8, consecutive-pose ban,
 // recency penalty, per-pose cooldowns, weighted pools + optional mood blend.
 static final class Picker {
  static final int HIST=8;
  static final long DEFAULT_COOLDOWN=45000L;
  final Random rng;
  final ArrayDeque<String> hist=new ArrayDeque<String>();
  final HashMap<String,Long> lastAt=new HashMap<String,Long>();
  String last="";
  Picker(Random r){rng=r;}
  void reset(){hist.clear();lastAt.clear();last="";}
  static long cooldown(String pose){
   if(pose==null)return DEFAULT_COOLDOWN;
   if(pose.equals("dance")||pose.equals("cheer")||pose.equals("point"))return 180000L;
   if(pose.equals("sit")||pose.equals("facepalm")||pose.equals("laugh")||pose.equals("excited")||pose.equals("proud")||pose.equals("yawn")||pose.equals("shy")||pose.equals("blush")||pose.equals("confused"))return 75000L;
   if(pose.equals("lookLeft")||pose.equals("lookDown")||pose.equals("peek")||pose.equals("look")||pose.equals("read")||pose.equals("type")||pose.equals("count")||pose.equals("wait"))return 30000L;
   return DEFAULT_COOLDOWN;
  }
  String pick(String kind,String mood,long nowMs){
   LinkedHashMap<String,Integer> w=new LinkedHashMap<String,Integer>();
   addPool(w,kind,1.0);
   if(mood!=null&&!mood.isEmpty())addPool(w,"mood:"+mood,0.5);
   if(w.isEmpty())addPool(w,"Other",1.0);
   return choose(w,nowMs);
  }
  void addPool(LinkedHashMap<String,Integer> w,String key,double scale){
   String[] entries=Rules.pool(key);
   for(String e:entries){
    int c=e.lastIndexOf(':');
    if(c<=0)continue;
    String pose=e.substring(0,c);
    int wt;
    try{wt=Integer.parseInt(e.substring(c+1));}catch(NumberFormatException bad){continue;}
    if(wt<=0||!Rules.isKnownPose(pose)||pose.equals("wow"))continue;
    int add=Math.max(1,(int)Math.round(wt*scale));
    Integer old=w.get(pose);
    w.put(pose,Integer.valueOf(old==null?add:old.intValue()+add));
   }
  }
  String choose(LinkedHashMap<String,Integer> w,long now){
   for(int pass=0;pass<3;pass++){
    ArrayList<String> names=new ArrayList<String>();
    ArrayList<Double> weights=new ArrayList<Double>();
    double total=0;
    for(Map.Entry<String,Integer> e:w.entrySet()){
     String p=e.getKey();
     if(!Rules.isKnownPose(p)||p.equals("wow"))continue;
     if(pass<2&&p.equals(last)&&w.size()>1)continue; // consecutive-pose ban
     double eff=e.getValue().doubleValue();
     Long at=lastAt.get(p);
     if(pass==0&&at!=null&&now>=at.longValue()&&now-at.longValue()<cooldown(p))continue;
     if(pass<2){
      int sz=hist.size(),pos=0;
      for(String h:hist){
       if(h.equals(p))eff/=(1.0+0.9*(sz-pos));
       pos++;
      }
     }
     if(eff<0.05)continue;
     names.add(p);weights.add(Double.valueOf(eff));total+=eff;
    }
    if(total<=0)continue;
    double roll=rng.nextDouble()*total;
    for(int i=0;i<names.size();i++){
     roll-=weights.get(i).doubleValue();
     if(roll<=0)return names.get(i);
    }
    return names.get(names.size()-1);
   }
   return "look";
  }
  void record(String pose,long nowMs){
   if(pose==null||pose.isEmpty())return;
   last=pose;
   lastAt.put(pose,Long.valueOf(nowMs));
   hist.addLast(pose);
   while(hist.size()>HIST)hist.pollFirst();
  }
  int recentCount(String pose){
   int n=0;
   for(String h:hist)if(h.equals(pose))n++;
   return n;
  }
  boolean usedRecently(String pose){return recentCount(pose)>0;}
 }

 // Seamless Mode (2.6) pure helpers — deterministic, JVM-testable, zero Android deps.
 static String envKey(long timeMs,boolean studying){
  if(studying)return "study";
  Calendar c=Calendar.getInstance(IST);c.setTimeInMillis(timeMs);
  int h=c.get(Calendar.HOUR_OF_DAY);
  if(h>=5&&h<12)return "morning";
  if(h>=12&&h<17)return "day";
  if(h>=17&&h<21)return "evening";
  return "night";
 }
 static boolean seamlessDark(long timeMs,boolean nightTintOn){
  if(!nightTintOn)return false;
  Calendar c=Calendar.getInstance(IST);c.setTimeInMillis(timeMs);
  int h=c.get(Calendar.HOUR_OF_DAY);
  return h>=21||h<5;
 }
 static String homePose(String stagePose){
  if(stagePose==null||stagePose.isEmpty())return "idle";
  if(stagePose.equals("blink"))return "blink";
  if(stagePose.equals("wave")||stagePose.equals("cheer")||stagePose.equals("dance"))return "wave";
  if(stagePose.equals("wave2"))return "wave2";
  if(stagePose.equals("wink")||stagePose.equals("smug")||stagePose.equals("blush"))return "wink";
  if(stagePose.equals("nap")||stagePose.equals("doze")||stagePose.equals("yawn")||stagePose.equals("rest")||stagePose.equals("sit"))return "nap";
  if(stagePose.equals("stand")||stagePose.equals("excited")||stagePose.equals("proud"))return "stand";
  if(stagePose.equals("think")||stagePose.equals("confused")||stagePose.equals("read")||stagePose.equals("count")||stagePose.equals("peek")||stagePose.equals("lookLeft")||stagePose.equals("lookDown")||stagePose.equals("look")||stagePose.equals("sideeye")||stagePose.equals("squint")||stagePose.equals("listen"))return "think";
  if(stagePose.equals("happy")||stagePose.equals("laugh")||stagePose.equals("shy"))return "happy";
  return "idle";
 }
 static boolean shouldJumpDown(int roll){
  return Math.floorMod(roll,3)==0;
 }
 static float easeOutBack(float t){
  if(t<=0f)return 0f;
  if(t>=1f)return 1f;
  float c1=1.40158f,c3=c1+1f,u=t-1f;
  return 1f+c3*u*u*u+c1*u*u;
 }
 static float easeOutCubic(float t){
  if(t<=0f)return 0f;
  if(t>=1f)return 1f;
  float u=1f-t;
  return 1f-u*u*u;
 }
 static float drawerDim(float xOffset,float yOffset,float yStep){
  // Android WallpaperManager defaults idle yOffset to 0.5f on launchers without vertical wallpaper steps.
  if(yStep<=0f||yStep>=1f)return 0f;
  float dy=Math.abs(yOffset-0.5f);
  float off=dy>0.12f?Math.min(1f,(dy-0.12f)/0.38f):0f;
  return 0.65f*off;
 }
 static int[] envPalette(String env){
  // Warm, crisp cream + soft lavender signature palettes (never muddy gray/black!)
  if("morning".equals(env))return new int[]{0xfffff2e2,0xffffe2d1,0xfff3daf0,0xff442c4f,0xff7b5a8a};
  if("day".equals(env))return new int[]{0xfffff6e3,0xfff7eefa,0xffe7dbf6,0xff3b2c44,0xff735e86};
  if("evening".equals(env))return new int[]{0xffffeedb,0xfff8d9e2,0xffdfd0f3,0xff412b49,0xff7b5b8a};
  if("study_night".equals(env))return new int[]{0xff443866,0xff56467e,0xff32284c,0xfffff6e8,0xffdccdf0};
  if("study".equals(env))return new int[]{0xfffaf6e8,0xffebf4ee,0xffdfeaf2,0xff2d4448,0xff59767a};
  // night: cozy pastel twilight lavender (warm, dreamy, glowing moon!)
  return new int[]{0xff40345e,0xff59477d,0xff2e2546,0xfffff6e8,0xffdfd0f2};
 }
 static float quadBezier(float p0,float p1,float p2,float t){
  float u=1f-t;
  return u*u*p0+2f*u*t*p1+t*t*p2;
 }
 static String safeLockGreeting(long timeMs){
  return safeLockGreeting(timeMs,"Friend");
 }
 static String safeDisplayName(String raw){
  if(raw==null)return "";
  StringBuilder b=new StringBuilder();
  for(int i=0;i<raw.length()&&b.length()<16;i++){
   char ch=raw.charAt(i);
   if(ch=='\n'||ch=='\r'||ch=='\t')continue;
   if(!Character.isISOControl(ch))b.append(ch);
  }
  return b.toString().trim();
 }
 static String displayNameOr(String rawName){
  String name=safeDisplayName(rawName);
  return name.isEmpty()?"Friend":name;
 }
 static String safeLockGreeting(long timeMs,String rawName){
  String name=displayNameOr(rawName);
  Calendar c=Calendar.getInstance(IST);c.setTimeInMillis(timeMs);
  int h=c.get(Calendar.HOUR_OF_DAY);
  if(h>=5&&h<12)return "Good morning, "+name+"!";
  if(h>=12&&h<17)return "Hi there, "+name+"!";
  if(h>=17&&h<21)return "Good evening, "+name+"!";
  return "Sweet night, "+name+"!";
 }
 static int lerpColor(int a,int b,float t){
  if(t<=0f)return a;
  if(t>=1f)return b;
  int aa=(a>>>24)&0xff,ar=(a>>>16)&0xff,ag=(a>>>8)&0xff,ab=a&0xff;
  int ba=(b>>>24)&0xff,br=(b>>>16)&0xff,bg=(b>>>8)&0xff,bb=b&0xff;
  return (((int)(aa+(ba-aa)*t))<<24)|(((int)(ar+(br-ar)*t))<<16)|(((int)(ag+(bg-ag)*t))<<8)|((int)(ab+(bb-ab)*t));
 }

 // ---------------------------------------------------------------------------
 // Perch 3.0: State machine, exact closed-form damped springs, interruptible
 // flight controller, strip slot geometry, and lockscreen rotation inertia.
 // Zero Android deps, zero per-frame allocations, JVM-verified by Check.java.
 // ---------------------------------------------------------------------------
 enum PerchState { SUSPENDED, LOCKSCREEN, HOME, DRAWER, FLY_TO_STRIP, STRIP, FLY_TO_HOME }

 static float clamp(float v,float lo,float hi){
  return v<lo?lo:(v>hi?hi:v);
 }
 static float wrapAngleRad(float a){
  float twoPi=(float)(Math.PI*2.0);
  while(a>Math.PI)a-=twoPi;
  while(a<-Math.PI)a+=twoPi;
  return a;
 }
 static boolean isTransientOverlayPkg(String pkg){
  if(pkg==null||pkg.isEmpty())return true;
  return pkg.equals("com.android.systemui")
   ||pkg.equals("com.android.inputmethod.latin")
   ||pkg.contains("inputmethod")
   ||pkg.contains(".keyboard")
   ||pkg.equals("com.oppo.quicksearchbox.overlay");
 }
 static boolean isDrawerClass(String cls){
  if(cls==null||cls.isEmpty())return false;
  String lo=cls.toLowerCase(Locale.US);
  return lo.contains("allapps")||lo.contains("drawer")||lo.contains("recents")
   ||lo.contains("overview")||lo.contains("taskstack")||lo.contains("recentapps")
   ||lo.contains("applist")||lo.contains("globalsearch");
 }
 static boolean isHomePkg(String pkg){
  return pkg!=null&&category(pkg).equals("Home");
 }

 static final class StripSlot {
  float cx,cy,size;
  void compute(int screenW,int stripH,int sizePct,int xPct,int yPct){
   float w=Math.max(1f,screenW);
   float h=Math.max(1f,stripH);
   float sz=h*clamp(sizePct,55,100)/100f;
   float x=(w-sz)*clamp(xPct,0,100)/100f;
   float y=(h-sz)*clamp(yPct,0,100)/100f;
   size=sz;
   cx=x+sz*0.5f;
   cy=y+sz*0.5f;
  }
 }

 // Exact closed-form analytical damped harmonic oscillator (Apple SwiftUI style).
 // Parameterized by response time (seconds) and damping ratio (1.0 = critical).
 static final class Spring {
  float value,velocity,target;
  float omega=14f,damping=1.0f;
  Spring(){}
  Spring(float responseSec,float dampingRatio){configure(responseSec,dampingRatio);}
  void configure(float responseSec,float dampingRatio){
   float r=Math.max(0.05f,responseSec);
   omega=(float)(Math.PI*2.0/r);
   damping=clamp(dampingRatio,0.2f,2.0f);
  }
  void snap(float v){value=v;target=v;velocity=0f;}
  void setTarget(float t){target=t;}
  float step(float dtSec){
   float dt=clamp(dtSec,0f,0.05f);
   if(dt<=0f)return value;
   float x0=value-target;
   float v0=velocity;
   if(damping<0.999f){
    float wd=omega*(float)Math.sqrt(1.0-damping*damping);
    float e=(float)Math.exp(-damping*omega*dt);
    float cos=(float)Math.cos(wd*dt);
    float sin=(float)Math.sin(wd*dt);
    float a=x0;
    float b=(v0+damping*omega*x0)/wd;
    value=target+e*(a*cos+b*sin);
    velocity=e*((b*wd-damping*omega*a)*cos-(a*wd+damping*omega*b)*sin);
   }else if(damping<=1.001f){
    float e=(float)Math.exp(-omega*dt);
    float c2=v0+omega*x0;
    float term=x0+c2*dt;
    value=target+term*e;
    velocity=(c2-omega*term)*e;
   }else{
    float s=(float)Math.sqrt(damping*damping-1.0);
    float r1=-omega*(damping-s);
    float r2=-omega*(damping+s);
    float c2=(v0-r1*x0)/(r2-r1);
    float c1=x0-c2;
    float e1=(float)Math.exp(r1*dt);
    float e2=(float)Math.exp(r2*dt);
    value=target+c1*e1+c2*e2;
    velocity=c1*r1*e1+c2*r2*e2;
   }
   return value;
  }
  boolean isSettled(float posEps,float velEps){
   return Math.abs(value-target)<=posEps&&Math.abs(velocity)<=velEps;
  }
 }

 // Interruptible continuous flight controller shared between HomeWall, FlyOverlay, and Stage.
 static final class FlightController {
  final Spring x=new Spring(0.46f,0.88f);
  final Spring y=new Spring(0.44f,0.92f);
  final Spring size=new Spring(0.42f,0.90f);
  final Spring bank=new Spring(0.32f,0.82f);
  final Spring stripAlpha=new Spring(0.28f,1.0f);
  boolean active=false;
  boolean toStrip=false;
  float elapsed=0f;
  void snapHome(float homeCx,float homeCy,float homeH){
   x.snap(homeCx);y.snap(homeCy);size.snap(homeH);bank.snap(0f);stripAlpha.snap(0f);
   active=false;toStrip=false;elapsed=0f;
  }
  void snapStrip(float stripCx,float stripCy,float stripSize){
   x.snap(stripCx);y.snap(stripCy);size.snap(stripSize);bank.snap(0f);stripAlpha.snap(1f);
   active=false;toStrip=true;elapsed=0f;
  }
  void startToStrip(float homeCx,float homeCy,float homeH,float stripCx,float stripCy,float stripSize){
   if(!active&&!toStrip){
    x.snap(homeCx);y.snap(homeCy);size.snap(homeH);bank.snap(0f);stripAlpha.snap(0f);
   }
   // Gentle outward curve impulse for a living swoop (preserved cleanly on mid-flight retarget!)
   if(!toStrip)x.velocity+=Math.max(420f,Math.abs(homeCx-stripCx)*2.1f);
   x.configure(0.44f,0.90f);y.configure(0.42f,0.95f);size.configure(0.40f,0.92f);
   x.setTarget(stripCx);y.setTarget(stripCy);size.setTarget(stripSize);
   bank.setTarget(0f);stripAlpha.setTarget(1f);
   if(!toStrip)bank.velocity=-2.2f;
   active=true;toStrip=true;elapsed=0f;
  }
  void startToHome(float stripCx,float stripCy,float stripSize,float homeCx,float homeCy,float homeH){
   if(!active&&toStrip){
    x.snap(stripCx);y.snap(stripCy);size.snap(stripSize);bank.snap(0f);stripAlpha.snap(1f);
   }
   if(toStrip)x.velocity+=Math.max(360f,Math.abs(homeCx-stripCx)*1.8f);
   x.configure(0.50f,0.82f);y.configure(0.48f,0.84f);size.configure(0.46f,0.82f);
   x.setTarget(homeCx);y.setTarget(homeCy);size.setTarget(homeH);
   bank.setTarget(0f);stripAlpha.setTarget(0f);
   if(toStrip)bank.velocity=1.9f;
   active=true;toStrip=false;elapsed=0f;
  }
  void startDrawerHover(float homeCx,float homeCy,float homeH){
   x.configure(0.36f,0.88f);y.configure(0.36f,0.88f);size.configure(0.36f,0.88f);
   x.setTarget(homeCx);y.setTarget(homeCy-homeH*0.10f);size.setTarget(homeH*0.84f);
   bank.setTarget(0f);stripAlpha.setTarget(0f);
   active=true;toStrip=false;elapsed=0f;
  }
  void step(float dtSec){
   float dt=clamp(dtSec,0f,0.05f);
   elapsed+=dt;
   x.step(dt);y.step(dt);size.step(dt);bank.step(dt);stripAlpha.step(dt);
   if(active&&isSettled()){
    x.snap(x.target);y.snap(y.target);size.snap(size.target);bank.snap(0f);stripAlpha.snap(stripAlpha.target);
    active=false;
   }
  }
  boolean isSettled(){
   return x.isSettled(1.5f,12f)&&y.isSettled(1.5f,12f)&&size.isSettled(1.5f,12f)
    &&bank.isSettled(0.01f,0.05f)&&stripAlpha.isSettled(0.01f,0.05f);
  }
  float progressClamp(float startY,float endY){
   float span=endY-startY;
   if(Math.abs(span)<1f)return 1f;
   return clamp((y.value-startY)/span,0f,1f);
  }
 }

 // Inertial drag-to-rotate controller for interactive Lockscreen / Home turntable.
 static final class InertiaYaw {
  static final float MAX_VEL=14.0f;
  static final float FRICTION=3.2f;
  static final float MAX_PITCH=0.28f;
  static final float TAP_SLOP_PX=18f;
  static final long TAP_MAX_MS=280L;
  float yawRad=0f,yawVel=0f;
  final Spring pitch=new Spring(0.38f,0.82f);
  boolean dragging=false;
  float downX=0f,downY=0f,lastX=0f,lastY=0f;
  long downMs=0L,lastMs=0L;
  void beginDrag(float x,float y,long nowMs){
   dragging=true;downX=x;downY=y;lastX=x;lastY=y;downMs=nowMs;lastMs=nowMs;yawVel=0f;
  }
  void moveDrag(float x,float y,float viewW,float viewH,long nowMs){
   if(!dragging)beginDrag(x,y,nowMs);
   float w=Math.max(180f,viewW);
   float h=Math.max(240f,viewH);
   float dx=x-lastX;
   float dy=y-lastY;
   float sens=(float)(Math.PI*2.4)/w;
   float dYaw=dx*sens;
   yawRad=wrapAngleRad(yawRad+dYaw);
   float dt=clamp((nowMs-lastMs)/1000f,0.004f,0.1f);
   float instVel=clamp(dYaw/dt,-MAX_VEL,MAX_VEL);
   yawVel=yawVel*0.45f+instVel*0.55f;
   float nextPitch=clamp(pitch.value+dy*(0.9f/h),-MAX_PITCH,MAX_PITCH);
   pitch.snap(nextPitch);
   lastX=x;lastY=y;lastMs=nowMs;
  }
  // Returns true if the gesture qualifies as a clean tap (triggers cute reaction).
  boolean endDrag(float x,float y,long nowMs){
   if(!dragging)return false;
   dragging=false;
   float dist=(float)Math.hypot(x-downX,y-downY);
   long dur=nowMs-downMs;
   pitch.setTarget(0f);
   if(dist<=TAP_SLOP_PX&&dur>=0L&&dur<=TAP_MAX_MS){
    yawVel=0f;
    return true;
   }
   // If user paused finger briefly before lifting, damp release throw.
   if(nowMs-lastMs>80L)yawVel=0f;
   else yawVel=clamp(yawVel,-MAX_VEL,MAX_VEL);
   return false;
  }
  void cancelDrag(){dragging=false;pitch.setTarget(0f);}
  void step(float dtSec){
   float dt=clamp(dtSec,0f,0.05f);
   if(!dragging){
    if(Math.abs(yawVel)>0.005f){
     yawRad=wrapAngleRad(yawRad+yawVel*dt);
     yawVel*=(float)Math.exp(-FRICTION*dt);
    }else yawVel=0f;
    pitch.step(dt);
   }
  }
  void nudgeYaw(float velRadPerSec){yawVel=clamp(yawVel+velRadPerSec,-MAX_VEL,MAX_VEL);}
  void reset(){dragging=false;yawRad=0f;yawVel=0f;pitch.snap(0f);}
 }

 // Deterministic state machine eliminating race conditions between HomeWall,
 // ColorOS 6 launcher/drawer, UsageEvents, keyguard, and screen power.
 static final class TransitionMachine {
  PerchState state=PerchState.SUSPENDED;
  String lastPkg="";
  boolean drawerOpen=false;
  boolean wallVisible=false;
  boolean interactive=false;
  boolean locked=false;
  boolean portrait=true;
  void reset(){
   state=PerchState.SUSPENDED;
   lastPkg="";drawerOpen=false;wallVisible=false;
   interactive=false;locked=false;portrait=true;
  }
  // Returns the new state after applying environment conditions.
  PerchState syncPowerAndLock(boolean isInteractive,boolean isLocked,boolean isPortrait){
   interactive=isInteractive;locked=isLocked;portrait=isPortrait;
   if(!interactive||!portrait){
    drawerOpen=false;
    state=PerchState.SUSPENDED;
    return state;
   }
   if(locked){
    drawerOpen=false;
    state=PerchState.LOCKSCREEN;
    return state;
   }
   if(state==PerchState.SUSPENDED||state==PerchState.LOCKSCREEN){
    state=wallVisible?PerchState.HOME:PerchState.FLY_TO_STRIP;
   }
   return state;
  }
  PerchState onWallVisibilityChanged(boolean visible){
   wallVisible=visible;
   if(!interactive||!portrait){state=PerchState.SUSPENDED;return state;}
   if(locked){state=PerchState.LOCKSCREEN;return state;}
   if(visible){
    if(state==PerchState.STRIP||state==PerchState.FLY_TO_STRIP||state==PerchState.SUSPENDED||state==PerchState.LOCKSCREEN){
     drawerOpen=false;
     state=PerchState.FLY_TO_HOME;
    }
   }else{
    drawerOpen=false;
    if(state==PerchState.HOME||state==PerchState.DRAWER||state==PerchState.FLY_TO_HOME){
     state=PerchState.FLY_TO_STRIP;
    }
   }
   return state;
  }
  // Returns true if this event caused a real foreground package/state transition.
  boolean onForegroundEvent(String pkg,String cls){
   if(!interactive||!portrait||locked)return false;
   if(isTransientOverlayPkg(pkg))return false;
   boolean home=isHomePkg(pkg);
   boolean drawer=home&&isDrawerClass(cls);
   if(home){
    boolean changed=!isHomePkg(lastPkg)||drawer!=drawerOpen;
    lastPkg=pkg;
    drawerOpen=drawer;
    if(drawer){
     if(state==PerchState.HOME||state==PerchState.FLY_TO_HOME)state=PerchState.DRAWER;
    }else if(state==PerchState.DRAWER){
     state=PerchState.HOME;
    }else if((state==PerchState.STRIP||state==PerchState.FLY_TO_STRIP)&&wallVisible){
     // Only return home when the wallpaper is actually visible. ColorOS sometimes
     // emits a launcher Home foreground event while an app is still launching;
     // treating that as "return home" caused the fly-back bug from the top strip.
     state=PerchState.FLY_TO_HOME;
    }
    return changed;
   }
   // Non-Home app launched! Always fly out if we were on Home/Drawer/FlyToHome,
   // even if lastPkg matched an older app (fixes v2.7 reopen-same-app bug!).
   boolean changed=!pkg.equals(lastPkg)||state==PerchState.HOME||state==PerchState.DRAWER||state==PerchState.FLY_TO_HOME;
   lastPkg=pkg;
   drawerOpen=false;
   if(state==PerchState.HOME||state==PerchState.DRAWER||state==PerchState.FLY_TO_HOME){
    state=PerchState.FLY_TO_STRIP;
   }
   return changed;
  }
  void onHomeReturnedFromWall(){
   if(isHomePkg(lastPkg))return;
   // Clear lastPkg so reopening the same app later triggers a fresh transition + reaction!
   lastPkg="";
   drawerOpen=false;
  }
  PerchState onDrawerVisibilityChanged(boolean open){
   if(!interactive||!portrait){drawerOpen=false;state=PerchState.SUSPENDED;return state;}
   if(locked){drawerOpen=false;state=PerchState.LOCKSCREEN;return state;}
   drawerOpen=open;
   if(open){
    if(state==PerchState.HOME||state==PerchState.FLY_TO_HOME||state==PerchState.DRAWER){
     state=PerchState.FLY_TO_STRIP;
    }
   }else if(wallVisible){
    onHomeReturnedFromWall();
    if(state==PerchState.STRIP||state==PerchState.FLY_TO_STRIP||state==PerchState.DRAWER){
     state=PerchState.FLY_TO_HOME;
    }
   }
   return state;
  }
  PerchState onFlightSettled(){
   if(state==PerchState.FLY_TO_STRIP)state=PerchState.STRIP;
   else if(state==PerchState.FLY_TO_HOME)state=drawerOpen?PerchState.DRAWER:PerchState.HOME;
   return state;
  }
  static boolean shouldPollFast(PerchState s){
   return s==PerchState.HOME||s==PerchState.DRAWER||s==PerchState.FLY_TO_STRIP
    ||s==PerchState.STRIP||s==PerchState.FLY_TO_HOME;
  }
  static long pollIntervalMs(PerchState s){
   if(s==PerchState.HOME||s==PerchState.DRAWER||s==PerchState.FLY_TO_STRIP||s==PerchState.FLY_TO_HOME)return 150L;
   if(s==PerchState.STRIP)return 220L;
   return 0L;
  }
 }

 // Legacy 2.3 ExpressionEngine kept API-compatible so older callers compile.
 // Stage now uses Rules.Picker. maybeReserveSurprise() deliberately never
 // returns "wow": surprise is only possible via the explicit Ring path.
 static final class ExpressionEngine {
   static final int HISTORY_SIZE = 8;
   static String[] recentPoses = new String[HISTORY_SIZE];
   static int histHead = 0;
   static void record(String poseKey){
     recentPoses[histHead]=poseKey;
     histHead = (histHead+1)%HISTORY_SIZE;
   }
   static boolean recentlyUsed(String poseKey){
     for(String p:recentPoses){if(p!=null&&p.equals(poseKey))return true;}
     return false;
   }
   static final int[] WEIGHTS=new int[]{8,6,7,5,9,4,6,3};
   static final String[] POSE_KEYS=new String[]{"wink","look","think","peek","rest","wave","stand","nap"};
   static final float[] EVENT_MULTIPLIER=new float[]{1.0f,1.2f,1.1f,1.3f,1.0f,1.1f,1.0f,1.0f,1.0f,1.0f,1.0f,1.0f};
   static String pickPose(String eventKind,java.util.Random rand){
     int n=POSE_KEYS.length;
     int[] eff=new int[n];
     for(int i=0;i<n;i++){
       int base=WEIGHTS[i];
       float mult=1.0f;
       if(eventKind!=null&&i<EVENT_MULTIPLIER.length)mult=EVENT_MULTIPLIER[i];
       base=(int)(base*mult);
       if(recentlyUsed(POSE_KEYS[i]))base/=2;
       eff[i]=base;
     }
     int total=0;for(int v:eff)total+=v;
     if(total<=0)total=1;
     int r=rand.nextInt(total);
     for(int i=0;i<n;i++){r-=eff[i];if(r<=0)return POSE_KEYS[i];}
     return POSE_KEYS[n-1];
   }
   static String maybeReserveSurprise(String eventKind,java.util.Random rand){return null;}
   static void resetHistory(){for(int i=0;i<HISTORY_SIZE;i++)recentPoses[i]=null;histHead=0;}
 }
}

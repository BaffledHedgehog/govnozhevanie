import jdk.jfr.consumer.*;
import java.nio.file.*; import java.time.*; import java.util.*;

public final class ServerProfileSummary {
  static void add(Map<String,Long> m,String k){m.merge(k,1L,Long::sum);}
  static String method(RecordedFrame f){var m=f.getMethod(); return m==null?"<no method>":m.getType().getName()+"."+m.getName()+m.getDescriptor();}
  static String thread(RecordedEvent e){var t=(RecordedThread)e.getValue("sampledThread"); return t==null?"<unknown>":t.getJavaName();}
  static List<Map.Entry<String,Long>> top(Map<String,Long> m){return m.entrySet().stream().sorted(Map.Entry.<String,Long>comparingByValue().reversed()).limit(30).toList();}
  static String map(Map<String,Long> m){var b=new StringBuilder("["); boolean first=true; for(var e:top(m)){if(!first)b.append(',');first=false;b.append("{\"method\":\"").append(q(e.getKey())).append("\",\"samples\":").append(e.getValue()).append('}');}return b.append(']').toString();}
  static String q(String s){return s.replace("\\","\\\\").replace("\"","\\\"").replace("\n","\\n");}
  static double num(RecordedEvent e,String f){Object v=e.getValue(f);return v instanceof Number n?n.doubleValue():Double.NaN;}
  public static void main(String[] a)throws Exception{
    Path in=Path.of(a.length>0?a[0]:".tools/performance-26.3/before.jfr"), out=Path.of(a.length>1?a[1]:".tools/performance-26.3/before-summary.json");
    Instant recordingStart=null;
    try(var scan=new RecordingFile(in)){while(scan.hasMoreEvents()){var time=scan.readEvent().getStartTime();if(recordingStart==null||time.isBefore(recordingStart))recordingStart=time;}}
    var allocationClasses=new HashMap<String,Long>();var allocationRoutes=new HashMap<String,Long>();var allocationFrames=new HashMap<String,Long>();var gcDetails=new ArrayList<String>();
    var serverEx=new HashMap<String,Long>(); var serverIn=new HashMap<String,Long>(); var allEx=new HashMap<String,Long>(); var serverRoutes=new HashMap<String,Long>(); var lssFrames=new HashMap<String,Long>(); long lssSamples=0; var tickMs=new ArrayList<Double>(); var gcMs=new ArrayList<Double>();
    var gcPauseMs=new ArrayList<Double>(); var cpu=new HashMap<String,double[]>(); long exec=0,nativeSamples=0,serverExec=0,serverNative=0; Instant min=null,max=null;
    try(var rf=new RecordingFile(in)){while(rf.hasMoreEvents()){var e=rf.readEvent(); Instant t=e.getStartTime();if(min==null||t.isBefore(min))min=t;if(max==null||t.isAfter(max))max=t;
      String name=e.getEventType().getName();
      if(name.equals("jdk.ExecutionSample")||name.equals("jdk.NativeMethodSample")){boolean nat=name.endsWith("NativeMethodSample");if(nat)nativeSamples++;else exec++;String th=thread(e);boolean st=th.equals("Server thread");if(st){if(nat)serverNative++;else serverExec++;}var tr=e.getStackTrace();if(tr!=null&&!tr.getFrames().isEmpty()){var fs=tr.getFrames();String ex=method(fs.get(0));add(allEx,th+" | "+ex);if(st){add(serverEx,ex);add(serverRoutes,ex+" <- "+method(fs.get(Math.min(2,fs.size()-1))));boolean lss=false;for(var f:fs){String fm=method(f);add(serverIn,fm);if(fm.startsWith("dev.vox.lss.")){add(lssFrames,fm);lss=true;}}if(lss)lssSamples++;}}}
      else if(name.equals("minecraft.ServerTickTime")){double n=num(e,"averageTickDuration");if(Double.isFinite(n))tickMs.add(n/1e6);}
      else if(name.equals("jdk.ObjectAllocationSample") && t.isAfter(recordingStart.plusSeconds(3)) && e.getThread()!=null && e.getThread().getJavaName().equals("Server thread")){
        long weight=e.getLong("weight");String type=((RecordedClass)e.getValue("objectClass")).getName();allocationClasses.merge(type,weight,Long::sum);
        var trace=e.getStackTrace();if(trace!=null&&!trace.getFrames().isEmpty()){
          var frames=trace.getFrames();allocationRoutes.merge(type+" <- "+method(frames.get(0))+" <- "+method(frames.get(Math.min(3,frames.size()-1))),weight,Long::sum);
          var seen=new HashSet<String>();for(var frame:frames){String fm=method(frame);if(seen.add(fm))allocationFrames.merge(fm,weight,Long::sum);}
        }
      }
      else if(name.equals("jdk.GarbageCollection")){gcMs.add(e.getDuration().toNanos()/1e6);Object pause=e.getValue("sumOfPauses");double paused=pause instanceof Duration d?d.toNanos()/1e6:pause instanceof Number n?n.doubleValue()/1e6:Double.NaN;gcPauseMs.add(paused);gcDetails.add("{\"start\":\""+t+"\",\"cause\":\""+q(e.getString("cause"))+"\",\"name\":\""+q(e.getString("name"))+"\",\"durationMs\":"+e.getDuration().toNanos()/1e6+",\"pauseMs\":"+paused+"}");}
      else if(name.equals("jdk.CPULoad")){double[] x=cpu.computeIfAbsent("process",k->new double[4]);x[0]+=num(e,"jvmUser");x[1]+=num(e,"jvmSystem");x[2]+=num(e,"machineTotal");x[3]++;}
      else if(name.equals("jdk.ThreadCPULoad")){var rt=e.getThread();String th=rt==null?"<unknown>":rt.getJavaName();double[] x=cpu.computeIfAbsent(th,k->new double[3]);x[0]+=num(e,"user");x[1]+=num(e,"system");x[2]++;}
    }}
    Collections.sort(tickMs);double mean=tickMs.stream().mapToDouble(x->x).average().orElse(0);double p95=tickMs.isEmpty()?0:tickMs.get((int)Math.ceil(tickMs.size()*.95)-1);double minTick=tickMs.stream().mapToDouble(x->x).min().orElse(0),maxTick=tickMs.stream().mapToDouble(x->x).max().orElse(0);double pauseTotal=gcPauseMs.stream().mapToDouble(x->x).sum();double gc=gcMs.stream().mapToDouble(x->x).sum();
    var b=new StringBuilder("{\n\"file\":\"").append(q(in.toString())).append("\",\"durationSeconds\":").append(min==null?0:Duration.between(min,max).toMillis()/1000.0).append(",\"executionSamples\":").append(exec).append(",\"nativeSamples\":").append(nativeSamples).append(",\"serverExecutionSamples\":").append(serverExec).append(",\"serverNativeSamples\":").append(serverNative).append(",\n\"serverExclusiveTop30\":").append(map(serverEx)).append(",\n\"serverInclusiveTop30\":").append(map(serverIn)).append(",\n\"serverTopRoutes\":").append(map(serverRoutes)).append(",\n\"lssSampleCount\":").append(lssSamples).append(",\n\"lssFramesTop30\":").append(map(lssFrames)).append(",\n\"allThreadsExclusiveTop30\":").append(map(allEx)).append(",\n\"tickTime\":{\"count\":").append(tickMs.size()).append(",\"meanMs\":").append(mean).append(",\"p95Ms\":").append(p95).append(",\"minMs\":").append(minTick).append(",\"maxMs\":").append(maxTick).append("},\"gc\":{\"count\":").append(gcMs.size()).append(",\"sumMs\":").append(gc).append(",\"sumOfPausesMs\":").append(pauseTotal).append(",\"eventsMs\":[");
    for(int i=0;i<gcMs.size();i++){if(i>0)b.append(',');b.append(gcMs.get(i));}b.append("],\"pauseEventsMs\":[");for(int i=0;i<gcPauseMs.size();i++){if(i>0)b.append(',');b.append(gcPauseMs.get(i));}b.append("],\"details\":[").append(String.join(",",gcDetails)).append("]},\n\"serverAllocationClassWeightsAfterWarmup\":").append(map(allocationClasses).replace("\"samples\"","\"estimatedBytes\"")).append(",\n\"serverAllocationRouteWeightsAfterWarmup\":").append(map(allocationRoutes).replace("\"samples\"","\"estimatedBytes\"")).append(",\n\"serverAllocationInclusiveWeightsAfterWarmup\":").append(map(allocationFrames).replace("\"samples\"","\"estimatedBytes\"")).append(",\n\"cpuLoadAveragesPercent\":{");boolean first=true;for(var en:cpu.entrySet()){if(!first)b.append(',');first=false;double[] x=en.getValue();b.append('"').append(q(en.getKey())).append("\":[").append(100*x[0]/x[x.length-1]).append(',').append(100*x[1]/x[x.length-1]);if(en.getKey().equals("process"))b.append(',').append(100*x[2]/x[3]);b.append(']');}b.append("}\n}\n");Files.writeString(out,b.toString());System.out.println(out+" written");
  }
}

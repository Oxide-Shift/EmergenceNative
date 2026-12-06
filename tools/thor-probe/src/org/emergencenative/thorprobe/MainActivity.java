// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.thorprobe;
import android.app.Activity;
import android.os.*;
import android.content.*;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
 private native String collectNative();
 private TextView status; private Button run,export; private File report;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private void appendDisplays(StringBuilder b){
  DisplayManager dm=(DisplayManager)getSystemService(DISPLAY_SERVICE);
  for(Display d:dm.getDisplays()){
   b.append("display id=").append(d.getDisplayId()).append(" name=").append(d.getName()).append(" flags=").append(d.getFlags()).append(" state=").append(d.getState()).append(" currentRefreshHz=").append(d.getRefreshRate()).append('\n');
   for(Display.Mode m:d.getSupportedModes())b.append("  mode id=").append(m.getModeId()).append(" width=").append(m.getPhysicalWidth()).append(" height=").append(m.getPhysicalHeight()).append(" refreshHz=").append(m.getRefreshRate()).append('\n');
  }
 }
 @Override public void onCreate(Bundle saved){super.onCreate(saved);report=new File(getFilesDir(),"thor-capabilities.txt");
  LinearLayout layout=new LinearLayout(this);layout.setOrientation(1);layout.setPadding(32,40,32,32);layout.setBackgroundColor(0xff15161a);
  status=new TextView(this);status.setTextColor(0xffeeeeee);status.setTextSize(17);status.setText("Data-free capability report. This checks capabilities, not game performance. No information is uploaded.");layout.addView(status);
  run=new Button(this);run.setText("Collect capability report");run.setOnClickListener(v->collect());layout.addView(run);
  export=new Button(this);export.setText("Export report");export.setEnabled(report.isFile());export.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"thor-capabilities.txt");startActivityForResult(i,1);});layout.addView(export);setContentView(layout);
  if(getIntent().getBooleanExtra("run_probe",false))collect();
 }
 private void collect(){
  run.setEnabled(false);export.setEnabled(false);status.setText("Collecting…");
  final StringBuilder b=new StringBuilder("Emergence Native capability probe v1\nHardware results: collected by owner on device\nSDK renderer pin: ebac1cf0d04bab0042a5dd6148b34ab3953e9c0d\n");
  b.append("model=").append(Build.MODEL).append(" manufacturer=").append(Build.MANUFACTURER).append(" sdk=").append(Build.VERSION.SDK_INT).append(" firmware=").append(Build.DISPLAY).append('\n');
  appendDisplays(b);
  PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);
  b.append("thermalHeadroomAPI=available since API30; one current sample, NaN means unavailable/rate-limited\n");
  try{b.append("thermalHeadroom=").append(pm.getThermalHeadroom(0)).append(" thermalStatus=").append(pm.getCurrentThermalStatus()).append('\n');}catch(RuntimeException ex){b.append("thermalSampleError=").append(ex.getClass().getSimpleName()).append('\n');}
  worker.execute(()->{
   try{
    try{System.loadLibrary("thorprobe");b.append(collectNative());}catch(LinkageError error){b.append("nativeProbeUnavailable=").append(error.toString()).append('\n');}
    File pending=new File(getFilesDir(),"thor-capabilities.tmp");
    try(FileOutputStream out=new FileOutputStream(pending)){out.write(b.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
    if(!pending.renameTo(report))throw new IOException("Could not commit report");
    runOnUiThread(()->{status.setText("Report ready. Export it below, or continue the owner-run Windows script.\n"+report.getAbsolutePath());run.setEnabled(true);export.setEnabled(true);});
   }catch(Exception ex){runOnUiThread(()->{status.setText("Report failed: "+ex.getMessage());run.setEnabled(true);});}
  });
 }
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==1&&result==RESULT_OK&&data!=null&&data.getData()!=null){
  try(InputStream in=new FileInputStream(report);OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new IOException("No output stream");byte[] buf=new byte[8192];int n;while((n=in.read(buf))>=0)out.write(buf,0,n);Toast.makeText(this,"Report exported",Toast.LENGTH_SHORT).show();}catch(IOException ex){Toast.makeText(this,"Export failed: "+ex.getMessage(),Toast.LENGTH_LONG).show();}
 }}
 @Override public void onDestroy(){worker.shutdown();super.onDestroy();}
}

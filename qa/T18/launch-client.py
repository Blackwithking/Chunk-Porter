import subprocess,os,time,pathlib,shutil,sys
q=pathlib.Path('F:/t18-farmtales')
report=pathlib.Path('F:/vibecode事情/MC模组/Chunk Porter-wt/t18/qa/T18')
shutil.copyfile(report/'farmtales-client.script', q/'farmtales-client.script')
env=os.environ.copy()
env['QA_SCRIPT']=str(q/'farmtales-client.script')
env['QA_OUT']=str(q/'qa-client-summary.txt')
f=report/'launcher-output.log'
with f.open('wb') as out:
    t=time.monotonic()
    p=subprocess.Popen(['cmd.exe','/d','/c',str(q/'launch-t18.bat')],cwd=str(q),stdout=out,stderr=subprocess.STDOUT,env=env)
    (report/'launcher-pid.txt').write_text(str(p.pid))
    print('START',p.pid,flush=True)
    try: code=p.wait(timeout=3600)
    except subprocess.TimeoutExpired:
        p.terminate();code=p.wait(timeout=30)
    print('EXIT',code,'SECONDS',round(time.monotonic()-t,1),flush=True)
    (report/'launcher-exit.txt').write_text(f'{code}\n')
summary=q/'qa-client-summary.txt'
if summary.exists(): shutil.copyfile(summary, report/'client-summary.txt')
print('SUMMARY_COPIED',summary.exists(),flush=True)

import sys, types
from aiohttp import web
from party_android_live_pipe import install_live_pipe
sys.modules['party_android_chat']=types.SimpleNamespace(ChatError=ValueError)
async def run(fn,token,action,args,**kw):
    assert action=='_direct_live'
    return token[0]*64,args['target']
app=web.Application()
install_live_pipe(app,types.SimpleNamespace(call=None),run,lambda:True)
web.run_app(app,host="127.0.0.1",port=19871)

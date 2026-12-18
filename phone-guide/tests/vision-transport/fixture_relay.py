from http.server import BaseHTTPRequestHandler, HTTPServer
import ssl, json, pathlib, base64, sys, zlib, struct
root=pathlib.Path(sys.argv[1])
def chunk(key,data):
 return struct.pack('>I',len(data))+key+data+struct.pack('>I',zlib.crc32(key+data))
png=b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',1,1,8,2,0,0,0))+chunk(b'IDAT',zlib.compress(b'\0\xff\0\x80'))+chunk(b'IEND',b'')
(root/'fixture.png').write_bytes(png)
sys.path.insert(0, str(pathlib.Path.cwd()/'vision-relay'))
import relay
def upstream(q, image):
 assert q=='Where?' and image=='data:image/png;base64,'+base64.b64encode(png).decode()
 return relay.validate_answer({'answer':'A','highlight':{'left':0,'top':0,'right':1,'bottom':1}})
original=relay.RelayHandler.do_POST
def redirect_test(self):
 if self.path=='/redirect':
  self.send_response(307)
  self.send_header('Location','https://localhost:'+str(self.server.server_port)+'/v1/guide')
  self.send_header('Content-Length','0')
  self.end_headers()
 else:
  original(self)
relay.RelayHandler.do_POST=redirect_test
srv=relay.RelayServer(('localhost',0),relay.Config('local-test-token-not-a-credential_01','stub-key'),upstream)
ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
ctx.load_cert_chain(root/'cert.pem',root/'key.pem')
srv.socket=ctx.wrap_socket(srv.socket,server_side=True)
(root/'port').write_text(str(srv.server_port))
srv.serve_forever()

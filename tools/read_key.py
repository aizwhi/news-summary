"""署名キー（環境変数 SIGNING_KEYSTORE_BASE64）を読んでファイルにする。
貼り付けで混ざった余分な文字や、落ちた末尾の = を直す。値そのものは決して出さない。
使いかた: python3 tools/read_key.py 出力先"""
import base64, os, re, sys

def clean(raw):
    s = '\n'.join(l for l in raw.splitlines() if not l.startswith('-----'))
    s = re.sub(r'^\s*SIGNING_KEYSTORE_BASE64\s*[=:]', '', s)
    body = re.sub(r'\s', '', s)
    ok = re.sub(r'[^A-Za-z0-9+/]', '', body)            # = は最後に付け直す
    return ok, len(re.sub(r'[A-Za-z0-9+/=]', '', body))

def expected(b):
    """PKCS12 の先頭に書いてある、全体の長さ（バイト）。わからなければ None"""
    if len(b) > 4 and b[0] == 0x30 and b[1] == 0x82: return 4 + b[2] * 256 + b[3]
    return None

def search(raw):
    """説明文などの中に埋もれた鍵を探す。先頭の形と、書いてある長さの両方が合うものだけ"""
    for text in (re.sub(r'\s', '', raw), raw):
        for m in re.finditer(r'MII', text):
            run = re.match(r'[A-Za-z0-9+/]+', text[m.start():]).group()
            if len(run) < 1000: continue
            b = base64.b64decode(run[:len(run) // 4 * 4] if len(run) % 4 == 1 else run + '=' * (-len(run) % 4))
            n = expected(b)
            if n and 700 < n <= len(b) and b[4:7] == b'\x02\x01\x03': return b[:n]   # 版の番号3 = PKCS12
    return None

def read(raw):
    b = search(raw)
    if b: return b, '読めました'
    s, junk = clean(raw)
    info = f'使える文字 {len(s)}、余分な文字 {junk}'
    if len(s) < 100: return None, f'短すぎます。別の値が入っているようです（{info}）'
    b = base64.b64decode(s[:len(s) // 4 * 4] if len(s) % 4 == 1 else s + '=' * (-len(s) % 4))
    n = expected(b)
    if n:
        if len(b) < n: return None, f'途中で切れています。全部で約{(n + 2) // 3 * 4}文字のはずが、{len(s)}文字しかありません（{info}）'
        return b[:n], f'読めました（{info}）'
    if b[:4] == b'\xfe\xed\xfe\xed' and len(s) % 4 != 1: return b, f'読めました（{info}）'
    return None, f'先頭が鍵ファイルの形ではありません。先頭が欠けているか、別の値が入っています（{info}）'

if __name__ == '__main__':
    b, why = read(os.environ.get('SIGNING_KEYSTORE_BASE64', ''))
    if b is None: print(f'::error::SIGNING_KEYSTORE_BASE64：{why}'); sys.exit(1)
    open(sys.argv[1], 'wb').write(b); print(why)

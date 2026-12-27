import json
from pathlib import Path
from rapidocr_onnxruntime import RapidOCR
base=Path(__file__).resolve().parents[2]
ocr=RapidOCR()
out={}
for n in (2,1,4,5,9,7):
    path=base/'test_bank_import_assets'/f'doc0_tab002_{n:02}.png'
    result,_=ocr(str(path))
    out[str(n)]='\n'.join(x[1] for x in (result or []))
    print(n,len(out[str(n)]),flush=True)
(base/'intensive_lr_hurricane_ocr.json').write_text(json.dumps(out,ensure_ascii=False,indent=2),encoding='utf-8')

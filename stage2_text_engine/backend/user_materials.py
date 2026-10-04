"""持久保存用户图片与文本，所有后续生成优先使用；与工作台共享候选结构。"""
import io
import os
import uuid
from pathlib import Path
from urllib.parse import quote
from PIL import Image, UnidentifiedImageError

PROJECT_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS_DIR = os.path.join(PROJECT_ROOT, "zj_wenlv_rag", "assets")
USER_UPLOAD_DIR = os.path.join(ASSETS_DIR, "user_uploads")
USER_IMG_DIR = os.path.join(USER_UPLOAD_DIR, "images")
USER_TEXT_DIR = os.path.join(USER_UPLOAD_DIR, "texts")
IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".webp", ".gif"}
TEXT_EXTS = {".txt", ".md", ".text"}
MAX_FILE_BYTES = 20 * 1024 * 1024
MAX_TEXT_BYTES = 1024 * 1024
MAX_FILES = 20


def _to_web_url(local_path: str) -> str:
    rel = os.path.relpath(local_path, USER_UPLOAD_DIR).replace(os.sep, "/")
    return "/user_uploads/" + "/".join(quote(seg) for seg in rel.split("/"))


def _read_text(path: str) -> str:
    for enc in ("utf-8-sig", "gbk"):
        try:
            return Path(path).read_text(encoding=enc).strip()
        except (UnicodeDecodeError, OSError):
            continue
    return ""


def _record(path: Path, kind: str) -> dict:
    return {"filename": path.name, "kind": kind, "size": path.stat().st_size,
            "image_url": _to_web_url(str(path)) if kind == "image" else "",
            "url": _to_web_url(str(path))}


def save_uploaded(files) -> list:
    files = list(files)
    if not files or len(files) > MAX_FILES:
        raise ValueError(f"每次请选择 1-{MAX_FILES} 个文件")
    # 整批先校验，再落盘，避免不支持的后续文件导致部分上传。
    prepared = []
    for f in files:
        name = os.path.basename((f.filename or "").replace("\\", "/")).strip()
        if not name or name.startswith(".") or any(c in name for c in '<>:"|?*'):
            raise ValueError("素材文件名无效")
        ext = Path(name).suffix.lower()
        if ext not in IMAGE_EXTS | TEXT_EXTS:
            raise ValueError("仅支持 JPG/PNG/WebP/GIF 图片和 TXT/MD/TEXT 文本")
        content = f.file.read(MAX_FILE_BYTES + 1)
        if not content or len(content) > MAX_FILE_BYTES:
            raise ValueError("素材不能为空，每个文件不得超过 20 MB")
        kind = "image" if ext in IMAGE_EXTS else "text"
        if kind == "image":
            try:
                with Image.open(io.BytesIO(content)) as image:
                    image.verify()
            except (UnidentifiedImageError, OSError, ValueError, Image.DecompressionBombError) as exc:
                raise ValueError("图片文件不可读取") from exc
        else:
            if len(content) > MAX_TEXT_BYTES:
                raise ValueError("每个文本素材不得超过 1 MB")
            for enc in ("utf-8-sig", "gbk"):
                try:
                    decoded = content.decode(enc)
                    if "\x00" in decoded:
                        raise ValueError("文本素材不能包含二进制内容")
                    break
                except UnicodeDecodeError:
                    pass
            else:
                raise ValueError("文本素材应使用 UTF-8 或 GBK 编码")
        prepared.append((name, kind, content))
    records = []
    for name, kind, content in prepared:
        directory = Path(USER_IMG_DIR if kind == "image" else USER_TEXT_DIR)
        directory.mkdir(parents=True, exist_ok=True)
        path = directory / name
        if path.exists():
            path = directory / f"{Path(name).stem}_{uuid.uuid4().hex[:8]}{Path(name).suffix}"
        path.write_bytes(content)
        records.append(_record(path, kind))
    return records


def list_materials() -> list:
    records = []
    for kind, directory in [("image", USER_IMG_DIR), ("text", USER_TEXT_DIR)]:
        if not os.path.isdir(directory):
            continue
        for path in sorted(Path(directory).iterdir()):
            if path.is_file():
                records.append(_record(path, kind))
    return records


def delete_material(kind: str, filename: str):
    if kind not in {"image", "text"} or not filename or filename != os.path.basename(filename.replace("\\", "/")):
        raise ValueError("素材标识无效")
    directory = Path(USER_IMG_DIR if kind == "image" else USER_TEXT_DIR).resolve()
    path = (directory / filename).resolve()
    if path.parent != directory:
        raise ValueError("素材路径无效")
    if not path.is_file():
        raise FileNotFoundError("素材不存在")
    path.unlink()


def get_text_context() -> str:
    if not os.path.isdir(USER_TEXT_DIR):
        return ""
    parts = []
    for name in sorted(os.listdir(USER_TEXT_DIR)):
        path = os.path.join(USER_TEXT_DIR, name)
        if os.path.isfile(path):
            text = _read_text(path)
            if text:
                parts.append(f"【{name}】\n{text}")
    return "【用户提供素材】\n" + "\n\n".join(parts) if parts else ""


def get_image_candidates() -> list:
    if not os.path.isdir(USER_IMG_DIR):
        return []
    images = []
    for path in sorted(Path(USER_IMG_DIR).iterdir()):
        if path.is_file() and path.suffix.lower() in IMAGE_EXTS:
            images.append({"local_path": os.path.relpath(path, ASSETS_DIR).replace(os.sep, "/"),
                           "abs_path": str(path.resolve()), "image_url": _to_web_url(str(path)),
                           "alt": path.name, "score": 1.0, "query": "用户上传",
                           "photographer": "", "photographer_url": "", "url": "", "source": "user"})
    return images

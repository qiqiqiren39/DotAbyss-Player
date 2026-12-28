"""Restore the transparent borders removed from Unity face sprites."""
from paths import D, OFFLINE, R, read, write
from decode import objects
from PIL import Image, ImageStat, ImageChops
from pathlib import Path
import re
import tempfile

FACE = re.compile(r'(normal|anger|closed|happy|fun|sad|shy|surprise|unique\d+)$', re.I)


def canvas(sprite, image):
    rect = sprite.m_Rect
    size = round(rect.width), round(rect.height)
    if size == image.size:
        return image, (0, 0)
    rd = sprite.m_RD
    atlas = sprite.m_SpriteAtlas.read() if sprite.m_SpriteAtlas else None
    if not atlas and sprite.m_AtlasTags:
        atlas = next((o.read() for o in sprite.assets_file.objects.values()
                      if o.type.name == 'SpriteAtlas' and o.peek_name() == sprite.m_AtlasTags[0]), None)
    if atlas:
        rd = next(v for k,v in atlas.m_RenderDataMap if k == sprite.m_RenderDataKey)
    crop, offset = rd.textureRect, rd.textureRectOffset
    # UnityPy has already flipped the crop into top-down PNG coordinates.
    left = round(offset.x)
    top = size[1] - round(offset.y) - image.height
    if (min(size) <= 0 or max(size) > 8192 or min(left, top) < 0
            or left + image.width > size[0] or top + image.height > size[1]
            or abs(crop.width-image.width) > 1 or abs(crop.height-image.height) > 1):
        raise ValueError('裁剪范围与原画布不符')
    out = Image.new('RGBA', size)
    out.paste(image.convert('RGBA'), (left, top))
    return out, (left, top)


def stage_png(image, path):
    image.save(path, compress_level=2)
    with Image.open(path) as saved:
        if saved.size != image.size or saved.tobytes() != image.tobytes():
            raise ValueError('PNG 校验失败')


def inspect(folder, bundle, tmp):
    meta = read(folder/'meta.json')
    if not meta['faces']:return dict(normal=[],repaired={},review={},excluded=['body only'])
    size = meta['faceContentRect']['sizeDelta']
    target = tuple(round(size[k]) for k in ('x','y'))
    result = dict(normal=[], repaired={}, review={}, excluded=[])
    sprites = None
    changes = []
    files = {p.stem.lower(): p for p in (folder/'faces').glob('*.png')}
    for name in sorted(files.keys() | meta['faces'].keys()):
        if not FACE.fullmatch(name):
            result['excluded'].append(name)
            continue
        try:
            dest = files[name]
            with Image.open(dest) as old:
                old.verify()
                if old.size == target:
                    result['normal'].append(name)
                    continue
            if not bundle:
                raise ValueError('无对应 PC 原包')
            if sprites is None:
                assets = list(objects(bundle))
                face_rect = next((r for r in (o.read() for o in assets if o.type.name=='RectTransform')
                                  if r.m_GameObject.read().m_Name=='FaceContent'), None)
                if not face_rect or any(abs(getattr(face_rect.m_AnchoredPosition,k) -
                         meta['faceContentRect']['anchoredPosition'][k]) > .01 or
                         abs(getattr(face_rect.m_SizeDelta,k)-size[k]) > .01 for k in ('x','y')):
                    raise ValueError('PC 表情容器与旧版不一致')
                sprites = {s.m_Name.lower(): s for s in
                           (o.read() for o in assets if o.type.name == 'Sprite')}
            if name not in sprites:
                raise ValueError('原包未找到同名表情')
            sprite = sprites[name]
            patch = sprite.image.convert('RGBA')
            fixed, xy = canvas(sprite, patch)
            if fixed.size == old.size:
                result['normal'].append(name)
                continue
            if fixed.size != target or old.size != patch.size:
                raise ValueError('版本或画布尺寸不一致')
            with Image.open(dest) as src:
                # Older exports use different texture compression. Compare visible
                # pixels and alpha, then pad the original without resampling it.
                original = src.convert('RGBA')
                diff = ImageChops.difference(original.convert('RGBa'),patch.convert('RGBa'))
                if max(ImageStat.Stat(diff).mean) > 5:
                    raise ValueError('贴图与 PC 原包差异过大')
                fixed.paste(original,xy)
            path = tmp/dest.name
            stage_png(fixed, path)
            changes.append((path, dest))
            meta['spriteSizes'][sprite.m_Name] = dict(width=fixed.width,height=fixed.height)
            result['repaired'][name] = dict(before=patch.size, canvas=fixed.size, xy=xy)
        except Exception as exc:
            result['review'][name] = str(exc)
    if changes:
        write(tmp/'meta.json',meta)
        changes.append((tmp/'meta.json',folder/'meta.json'))
        # Keep originals until all PNGs and metadata have been installed.
        import shutil
        for _, dest in changes:
            shutil.copyfile(dest,tmp/('original-'+dest.name))
        done = []
        try:
            for src,dest in changes:
                src.replace(dest)
                done.append(dest)
        except Exception:
            for dest in reversed(done):
                (tmp/('original-'+dest.name)).replace(dest)
            raise
    return result


def audit(bundles):
    lookup = {}
    for n,p in bundles.values():
        match = re.search(r'charastand(\d+[gx]?)\.prefab_',n)
        if match and p and Path(p).is_file():
            lookup[match[1]] = p
    rows = {}
    for file in sorted((OFFLINE/'data/chara').glob('*/meta.json')):
        key = file.parent.name
        try:
            with tempfile.TemporaryDirectory(dir=D/'staging') as tmp:
                rows[key] = inspect(file.parent, lookup.get(key),Path(tmp))
        except Exception as e:
            rows[key] = dict(review={'asset':str(e)})
    totals = {k:sum(len(v.get(k,[])) for v in rows.values())
              for k in ('normal','repaired','review','excluded')}
    totals['sets'] = len(rows)
    totals['changedSets'] = sum(bool(v.get('repaired')) for v in rows.values())
    report = dict(stats=totals, portraits=rows)
    write(R/'portraits.json',report)
    if totals['repaired']:
        history = R/'portrait-repairs.json'
        records = read(history) if history.exists() else {}
        for key,row in rows.items():
            if row.get('repaired'):
                records.setdefault(key,{}).update(row['repaired'])
        write(history,records)
    print('立绘校验:',totals)


if __name__ == '__main__':
    from catalog import scan,locate
    audit(scan(locate())[2])

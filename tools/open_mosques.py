"""Check: how many mosques does the free Overture Maps places data have in Saudi Arabia?"""
import sys, math, duckdb
rel = sys.argv[1]
c = duckdb.connect()
c.sql("install httpfs; load httpfs; set s3_region='us-west-2'")
src = f"read_parquet('s3://overturemaps-us-west-2/release/{rel}/theme=places/type=place/*', hive_partitioning=1)"
cols = [r[0] for r in c.sql(f"describe select * from {src}").fetchall()]
print(cols)
cat = " || ".join(f"coalesce(to_json({k})::varchar,'')" for k in ("categories", "taxonomy", "basic_category") if k in cols)
rows = c.sql(f"""select names.primary, bbox.ymin, bbox.xmin, confidence, {cat}, to_json(sources)::varchar
  from {src} where bbox.xmin between 34 and 56 and bbox.ymin between 16 and 33
  and (({cat}) ilike '%mosque%' or regexp_matches(names.primary, 'مسجد|جامع |مصلى|[Mm]osque|[Mm]asjid'))""").fetchall()
print("total box", len(rows))
near = []
for n, la, lo, cf, ct, s in rows:
    d = math.hypot((la - 24.6469) * 111.2, (lo - 46.5652) * 101)
    if d < 2.5: near.append((round(d, 2), n, round(la, 5), round(lo, 5), round(cf or 0, 2), ct[:70], s[:160]))
near.sort()
print("near", len(near))
for r in near: print(r)
print("riyadh", sum(1 for r in rows if 24.4 < r[1] < 25.0 and 46.4 < r[2] < 47.0))

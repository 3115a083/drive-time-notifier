CREATE TABLE source (
  id text PRIMARY KEY, version text NOT NULL, license text NOT NULL, attribution text NOT NULL,
  modified text NOT NULL, archive_allowed boolean NOT NULL DEFAULT false,
  retention interval NOT NULL CHECK (retention > interval '0 days')
);
-- Use a new source id per feed revision. Grant write access only to approved ingestion jobs.
CREATE TABLE observation (
  source text REFERENCES source(id), segment text, direction text, observed_at timestamptz,
  collected_at timestamptz NOT NULL DEFAULT now(), speed numeric CHECK(speed BETWEEN 0 AND 250),
  status text NOT NULL, quality numeric CHECK(quality BETWEEN 0 AND 1),
  PRIMARY KEY(source,segment,direction,observed_at)
);
CREATE INDEX recent ON observation(observed_at);
CREATE VIEW hourly AS
 SELECT source,segment,direction,date_trunc('hour',observed_at) AS hour,
        avg(speed) AS mean_speed,count(speed) AS samples
 FROM observation WHERE quality>=0.9 GROUP BY 1,2,3,4;

-- Only independent, comparable, complete journeys. Never derive a denominator from incident counts.
CREATE TABLE journey_sample (
 source text REFERENCES source(id), corridor text, departure timestamptz, holiday boolean NOT NULL,
 seconds int NOT NULL CHECK(seconds>0), reference_seconds int NOT NULL CHECK(reference_seconds>0),
 PRIMARY KEY(source,corridor,departure)
);
CREATE VIEW distribution AS
 SELECT j.source,corridor,holiday,extract(isodow FROM departure AT TIME ZONE 'Europe/Berlin') AS weekday,
   floor(extract(epoch FROM (departure AT TIME ZONE 'Europe/Berlin')::time)/1800) AS slot,
   count(*) AS n,100.0*count(*) FILTER(WHERE seconds-reference_seconds>=300)/count(*) AS risk,
   percentile_disc(ARRAY[0.5,0.8,0.9,0.95]) WITHIN GROUP(ORDER BY seconds) AS quantiles
 FROM journey_sample j JOIN source s ON s.id=j.source WHERE s.archive_allowed
 GROUP BY 1,2,3,4,5 HAVING count(*)>=30;

-- Schedule both statements daily, including after licence withdrawal.
DELETE FROM observation o USING source s WHERE o.source=s.id AND
 (NOT s.archive_allowed OR o.observed_at<now()-s.retention);
DELETE FROM journey_sample j USING source s WHERE j.source=s.id AND
 (NOT s.archive_allowed OR j.departure<now()-s.retention);

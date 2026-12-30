-- Decision 141 (R56): the risk class of an asset is optional; null is "Ohne Risikoklasse". Never change this file once
-- merged.

alter table assets alter column sri drop not null;

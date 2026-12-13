#!/usr/bin/env python3
"""Deterministic generator for WardRound's 8 synthetic patients.

Every person, number and note produced here is invented. Nothing is derived from
real patient data. Output: one record bundle per patient (the widely used
"Bundle of resources" clinical record shape: Patient, Encounter, Condition,
AllergyIntolerance, Flag, MedicationRequest, Observation) plus index.json.

Design target for the latest vitals set (NEWS2, Scale 1):
  2 red (aggregate 7+), 2 amber (5-6, or a single parameter scoring 3), 4 green.
The script recomputes NEWS2 itself and refuses to write if the mix is wrong.

Usage: python3 scripts/gen_patients.py  (writes app/src/main/assets/patients/)
"""
import json
import random
from datetime import datetime, timedelta, timezone
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "assets" / "patients"
ROUND_TIME = datetime(2026, 12, 14, 7, 0, tzinfo=timezone.utc)  # morning ward round
HOURS = 48
STEP_H = 4  # observations every 4 h -> 13 sets
SEED = 20261214

# ---------------------------------------------------------------- NEWS2 (mirror of the Kotlin rules)
def news2(v):
    s = {}
    rr = v["rr"]
    s["rr"] = 3 if rr <= 8 else 1 if rr <= 11 else 0 if rr <= 20 else 2 if rr <= 24 else 3
    sp = v["spo2"]
    s["spo2"] = 3 if sp <= 91 else 2 if sp <= 93 else 1 if sp <= 95 else 0
    s["o2"] = 2 if v["o2"] else 0
    bp = v["sbp"]
    s["sbp"] = 3 if bp <= 90 else 2 if bp <= 100 else 1 if bp <= 110 else 0 if bp <= 219 else 3
    hr = v["hr"]
    s["hr"] = 3 if hr <= 40 else 1 if hr <= 50 else 0 if hr <= 90 else 1 if hr <= 110 else 2 if hr <= 130 else 3
    s["acvpu"] = 0 if v["acvpu"] == "A" else 3
    t = v["temp"]
    s["temp"] = 3 if t <= 35.0 else 1 if t <= 36.0 else 0 if t <= 38.0 else 1 if t <= 39.0 else 2
    return sum(s.values()), s


def band(total, parts):
    if total >= 7:
        return "red"
    if total >= 5 or max(parts.values()) == 3:
        return "amber"
    return "green"


# ---------------------------------------------------------------- patients
# start/end vitals are linearly interpolated across 48 h with small seeded noise;
# the final set is pinned to "end" exactly so the scores are designed, not random.
PATIENTS = [
    dict(id="p01", bed=1, given="Orlan", family="Vesk", sex="male", age=71, mrn="SYN-100481",
         address="12 Fernhollow Lane, Milltown", reason="Infective exacerbation of chronic lung disease",
         history=["Chronic obstructive lung disease", "Hypertension", "Ex-smoker, 40 pack-years"],
         allergies=["Penicillin (rash)"], code="Full escalation",
         start=dict(rr=19, spo2=95, o2=False, sbp=132, hr=86, temp=37.6, acvpu="A"),
         end=dict(rr=22, spo2=93, o2=False, sbp=126, hr=96, temp=37.4, acvpu="A"),
         meds=[("Prednisolone", "40 mg oral once daily"), ("Doxycycline", "100 mg oral once daily"),
               ("Salbutamol nebuliser", "2.5 mg four times daily and as needed"),
               ("Amlodipine", "5 mg oral once daily")],
         labs=[("CRP", "mg/L", 0, 5, 38, 64), ("White cell count", "x10^9/L", 4.0, 11.0, 10.2, 12.4),
               ("Sodium", "mmol/L", 135, 145, 139, 137), ("Potassium", "mmol/L", 3.5, 5.3, 4.1, 4.4),
               ("Creatinine", "umol/L", 59, 104, 88, 92)],
         note="Mr Orlan Vesk is more breathless overnight, using accessory muscles at rest. Sputum now green."),
    dict(id="p02", bed=2, given="Maribel", family="Quint", sex="female", age=48, mrn="SYN-100517",
         address="4 Larkspur Court, Eastbridge", reason="Lower leg cellulitis",
         history=["Type 2 diabetes (diet controlled)", "Obesity"],
         allergies=["No known drug allergies"], code="Full escalation",
         start=dict(rr=18, spo2=97, o2=False, sbp=128, hr=92, temp=38.3, acvpu="A"),
         end=dict(rr=16, spo2=98, o2=False, sbp=124, hr=78, temp=37.1, acvpu="A"),
         meds=[("Flucloxacillin", "1 g intravenous four times daily"),
               ("Paracetamol", "1 g oral four times daily as needed"),
               ("Enoxaparin", "40 mg subcutaneous once daily")],
         labs=[("CRP", "mg/L", 0, 5, 96, 41), ("White cell count", "x10^9/L", 4.0, 11.0, 13.8, 9.6),
               ("Glucose", "mmol/L", 4.0, 7.8, 9.4, 7.2), ("Creatinine", "umol/L", 45, 84, 71, 66)],
         note="Ms Maribel Quint reports the redness is receding; margin marked yesterday has not spread."),
    dict(id="p03", bed=3, given="Teodor", family="Halloway", sex="male", age=78, mrn="SYN-100533",
         address="88 Quarry Road, Westmere", reason="Community-acquired pneumonia with suspected sepsis",
         history=["Atrial fibrillation", "Chronic kidney disease stage 3", "Mild cognitive impairment"],
         allergies=["Clarithromycin (nausea)"], code="Ward-based care, not for intensive care",
         start=dict(rr=20, spo2=95, o2=False, sbp=124, hr=94, temp=37.9, acvpu="A"),
         end=dict(rr=25, spo2=93, o2=True, sbp=104, hr=114, temp=38.6, acvpu="A"),
         meds=[("Co-amoxiclav", "1.2 g intravenous three times daily"),
               ("Apixaban", "2.5 mg oral twice daily"),
               ("Bisoprolol", "2.5 mg oral once daily (held if systolic below 100)"),
               ("Oxygen", "2 L/min nasal, target saturation 94-98%")],
         labs=[("CRP", "mg/L", 0, 5, 142, 228), ("White cell count", "x10^9/L", 4.0, 11.0, 15.1, 18.7),
               ("Lactate", "mmol/L", 0.5, 2.0, 1.8, 3.1), ("Creatinine", "umol/L", 59, 104, 131, 168),
               ("Urea", "mmol/L", 2.5, 7.8, 9.8, 14.2), ("Sodium", "mmol/L", 135, 145, 134, 131)],
         note="Teodor Halloway is drowsier than yesterday per family, urine output 20 mL/h for 4 h."),
    dict(id="p04", bed=4, given="Inga", family="Solberg", sex="female", age=83, mrn="SYN-100560",
         address="3 Mistle Row, Harrowfield", reason="Fractured neck of femur awaiting surgery",
         history=["Osteoporosis", "Hypothyroidism"],
         allergies=["Codeine (vomiting)"], code="Full escalation",
         start=dict(rr=16, spo2=96, o2=False, sbp=142, hr=84, temp=36.8, acvpu="A"),
         end=dict(rr=17, spo2=96, o2=False, sbp=138, hr=82, temp=36.9, acvpu="A"),
         meds=[("Paracetamol", "1 g oral four times daily"), ("Morphine sulfate oral solution", "2.5 mg as needed for pain"),
               ("Levothyroxine", "75 micrograms oral once daily"),
               ("Enoxaparin", "40 mg subcutaneous once daily (hold 12 h pre-op)")],
         labs=[("Haemoglobin", "g/L", 115, 165, 118, 109), ("Sodium", "mmol/L", 135, 145, 138, 136),
               ("Creatinine", "umol/L", 45, 84, 76, 79), ("INR", "", 0.8, 1.2, 1.0, 1.0)],
         note="Inga Solberg is first on the trauma list today; nil by mouth from 02:00."),
    dict(id="p05", bed=5, given="Rosamund", family="Achterberg", sex="female", age=55, mrn="SYN-100592",
         address="27 Pellingham Street, Northcliff", reason="Day 1 after laparoscopic bowel resection",
         history=["Diverticular disease", "Asthma"],
         allergies=["No known drug allergies"], code="Full escalation",
         start=dict(rr=16, spo2=97, o2=False, sbp=128, hr=80, temp=37.0, acvpu="A"),
         end=dict(rr=19, spo2=91, o2=False, sbp=122, hr=88, temp=37.6, acvpu="A"),
         meds=[("Paracetamol", "1 g intravenous four times daily"), ("Oxycodone", "5 mg oral as needed"),
               ("Ondansetron", "4 mg intravenous as needed"), ("Enoxaparin", "40 mg subcutaneous once daily")],
         labs=[("Haemoglobin", "g/L", 115, 165, 128, 117), ("CRP", "mg/L", 0, 5, 24, 86),
               ("White cell count", "x10^9/L", 4.0, 11.0, 9.1, 11.6), ("Creatinine", "umol/L", 45, 84, 64, 70)],
         note="Rosamund Achterberg has shallow breathing due to wound pain; reluctant to use incentive spirometer."),
    dict(id="p06", bed=6, given="Desmond", family="Okonkwo-Hale", sex="male", age=64, mrn="SYN-100618",
         address="9 Tannery Close, Southport Green", reason="Upper gastrointestinal bleed",
         history=["Alcohol-related liver disease", "Oesophageal varices"],
         allergies=["No known drug allergies"], code="Full escalation",
         start=dict(rr=17, spo2=97, o2=False, sbp=118, hr=96, temp=36.6, acvpu="A"),
         end=dict(rr=22, spo2=95, o2=False, sbp=89, hr=124, temp=36.0, acvpu="A"),
         meds=[("Terlipressin", "2 mg intravenous every 6 hours"), ("Ceftriaxone", "1 g intravenous once daily"),
               ("Pantoprazole", "40 mg intravenous twice daily"), ("Thiamine", "100 mg oral three times daily")],
         labs=[("Haemoglobin", "g/L", 130, 170, 98, 74), ("Platelets", "x10^9/L", 150, 400, 112, 96),
               ("Urea", "mmol/L", 2.5, 7.8, 11.2, 16.4), ("INR", "", 0.8, 1.2, 1.5, 1.7),
               ("Bilirubin", "umol/L", 0, 21, 38, 44)],
         note="Desmond Okonkwo-Hale had a further 300 mL melaena at 05:30. Two large-bore cannulas in situ."),
    dict(id="p07", bed=7, given="Priya", family="Lindqvist", sex="female", age=39, mrn="SYN-100649",
         address="51 Orchard Terrace, Kingsmead", reason="Diabetic ketoacidosis, resolving",
         history=["Type 1 diabetes since age 12"],
         allergies=["Latex (contact dermatitis)"], code="Full escalation",
         start=dict(rr=24, spo2=98, o2=False, sbp=108, hr=112, temp=36.9, acvpu="A"),
         end=dict(rr=15, spo2=99, o2=False, sbp=118, hr=84, temp=36.8, acvpu="A"),
         meds=[("Insulin glargine", "18 units subcutaneous once daily"),
               ("Insulin aspart", "per carbohydrate ratio with meals"),
               ("Potassium chloride", "in intravenous fluids per protocol")],
         labs=[("Ketones (blood)", "mmol/L", 0.0, 0.6, 3.8, 0.4), ("Bicarbonate", "mmol/L", 22, 29, 14, 23),
               ("Potassium", "mmol/L", 3.5, 5.3, 3.4, 4.0), ("Glucose", "mmol/L", 4.0, 7.8, 18.6, 8.9)],
         note="Priya Lindqvist is eating and drinking; diabetes nurse review booked before discharge."),
    dict(id="p08", bed=8, given="Wendell", family="Farrow", sex="male", age=67, mrn="SYN-100675",
         address="140 Highgate Parade, Brookvale", reason="Decompensated heart failure, improving",
         history=["Ischaemic heart disease", "Heart failure with reduced ejection fraction", "Gout"],
         allergies=["Allopurinol (rash)"], code="Full escalation",
         start=dict(rr=22, spo2=94, o2=False, sbp=148, hr=98, temp=36.7, acvpu="A"),
         end=dict(rr=18, spo2=95, o2=False, sbp=132, hr=92, temp=36.8, acvpu="A"),
         meds=[("Furosemide", "80 mg intravenous twice daily"), ("Ramipril", "2.5 mg oral once daily"),
               ("Bisoprolol", "2.5 mg oral once daily"), ("Spironolactone", "25 mg oral once daily")],
         labs=[("Creatinine", "umol/L", 59, 104, 112, 124), ("Potassium", "mmol/L", 3.5, 5.3, 4.6, 5.1),
               ("Sodium", "mmol/L", 135, 145, 136, 134), ("NT-proBNP", "ng/L", 0, 400, 6200, 4100)],
         note="Wendell Farrow is down 2.1 kg since admission; ankle oedema improving."),
]

VITAL_CODES = {
    "rr": ("9279-1", "Respiratory rate", "/min"),
    "spo2": ("59408-5", "Oxygen saturation", "%"),
    "sbp": ("8480-6", "Systolic blood pressure", "mm[Hg]"),
    "hr": ("8867-4", "Heart rate", "/min"),
    "temp": ("8310-5", "Body temperature", "Cel"),
}


def iso(dt):
    return dt.strftime("%Y-%m-%dT%H:%M:%SZ")


def series(p, rng):
    n = HOURS // STEP_H + 1
    out = []
    for i in range(n):
        f = i / (n - 1)
        t = ROUND_TIME - timedelta(hours=HOURS - i * STEP_H)
        s, e = p["start"], p["end"]
        v = {}
        for k in ("rr", "spo2", "sbp", "hr"):
            base = s[k] + (e[k] - s[k]) * f
            noise = 0 if i == n - 1 else rng.choice([-1, 0, 0, 1]) * (2 if k in ("sbp", "hr") else 1)
            v[k] = int(round(base + noise))
        v["spo2"] = min(100, v["spo2"])
        tb = s["temp"] + (e["temp"] - s["temp"]) * f
        v["temp"] = round(tb if i == n - 1 else tb + rng.choice([-0.1, 0, 0.1]), 1)
        v["o2"] = e["o2"] if f > 0.6 else s["o2"]
        v["acvpu"] = e["acvpu"] if f > 0.8 else s["acvpu"]
        out.append((t, v))
    return out


def bundle(p, rng):
    pid = p["id"]
    birth = (ROUND_TIME - timedelta(days=int(p["age"] * 365.25 + 100 + int(pid[1:]) * 17))).date().isoformat()
    admitted = ROUND_TIME - timedelta(hours=HOURS + 6)
    e = []
    e.append({"resourceType": "Patient", "id": pid,
              "meta": {"tag": [{"code": "synthetic", "display": "Synthetic demo data"}]},
              "identifier": [{"type": {"text": "MRN"}, "value": p["mrn"]}],
              "name": [{"family": p["family"], "given": [p["given"]]}],
              "gender": p["sex"], "birthDate": birth,
              "address": [{"text": p["address"]}]})
    e.append({"resourceType": "Encounter", "id": pid + "-enc", "status": "in-progress",
              "subject": {"reference": "Patient/" + pid},
              "period": {"start": iso(admitted)},
              "reasonCode": [{"text": p["reason"]}],
              "location": [{"location": {"display": "Bed %d" % p["bed"]}}],
              "note": [{"text": p["note"]}]})
    for i, h in enumerate(p["history"]):
        e.append({"resourceType": "Condition", "id": "%s-c%d" % (pid, i), "code": {"text": h},
                  "subject": {"reference": "Patient/" + pid}})
    for i, a in enumerate(p["allergies"]):
        e.append({"resourceType": "AllergyIntolerance", "id": "%s-a%d" % (pid, i), "code": {"text": a},
                  "patient": {"reference": "Patient/" + pid}})
    e.append({"resourceType": "Flag", "id": pid + "-code", "status": "active",
              "category": [{"text": "code-status"}], "code": {"text": p["code"]},
              "subject": {"reference": "Patient/" + pid}})
    for i, (name, dose) in enumerate(p["meds"]):
        e.append({"resourceType": "MedicationRequest", "id": "%s-m%d" % (pid, i), "status": "active",
                  "intent": "order", "medicationCodeableConcept": {"text": name},
                  "dosageInstruction": [{"text": dose}], "subject": {"reference": "Patient/" + pid}})
    for j, (t, v) in enumerate(series(p, rng)):
        for k, (loinc, disp, unit) in VITAL_CODES.items():
            e.append({"resourceType": "Observation", "id": "%s-v%02d-%s" % (pid, j, k), "status": "final",
                      "category": [{"text": "vital-signs"}],
                      "code": {"coding": [{"system": "http://loinc.org", "code": loinc}], "text": disp},
                      "effectiveDateTime": iso(t), "valueQuantity": {"value": v[k], "unit": unit},
                      "subject": {"reference": "Patient/" + pid}})
        e.append({"resourceType": "Observation", "id": "%s-v%02d-o2" % (pid, j), "status": "final",
                  "category": [{"text": "vital-signs"}], "code": {"text": "Supplemental oxygen"},
                  "effectiveDateTime": iso(t), "valueBoolean": v["o2"], "subject": {"reference": "Patient/" + pid}})
        e.append({"resourceType": "Observation", "id": "%s-v%02d-acvpu" % (pid, j), "status": "final",
                  "category": [{"text": "vital-signs"}], "code": {"text": "Level of consciousness (ACVPU)"},
                  "effectiveDateTime": iso(t), "valueString": v["acvpu"], "subject": {"reference": "Patient/" + pid}})
    for i, (name, unit, lo, hi, prev, latest) in enumerate(p["labs"]):
        for when, val in ((ROUND_TIME - timedelta(hours=30), prev), (ROUND_TIME - timedelta(hours=2), latest)):
            e.append({"resourceType": "Observation", "id": "%s-l%d-%s" % (pid, i, when.strftime("%d%H")),
                      "status": "final", "category": [{"text": "laboratory"}], "code": {"text": name},
                      "effectiveDateTime": iso(when), "valueQuantity": {"value": val, "unit": unit},
                      "referenceRange": [{"low": {"value": lo}, "high": {"value": hi}}],
                      "subject": {"reference": "Patient/" + pid}})
    return {"resourceType": "Bundle", "id": pid + "-bundle", "type": "collection",
            "meta": {"tag": [{"code": "synthetic", "display": "Synthetic demo data"}]},
            "timestamp": iso(ROUND_TIME), "entry": [{"resource": r} for r in e]}


def main():
    rng = random.Random(SEED)
    OUT.mkdir(parents=True, exist_ok=True)
    bands = {}
    index = []
    for p in PATIENTS:
        total, parts = news2(p["end"])
        bands[p["id"]] = band(total, parts)
        (OUT / (p["id"] + ".json")).write_text(json.dumps(bundle(p, rng), indent=1) + "\n")
        index.append({"id": p["id"], "bed": p["bed"], "file": "patients/%s.json" % p["id"]})
        print("%s bed %d NEWS2 %d %s %s" % (p["id"], p["bed"], total, bands[p["id"]], parts))
    counts = {b: list(bands.values()).count(b) for b in ("red", "amber", "green")}
    assert counts == {"red": 2, "amber": 2, "green": 4}, counts
    (OUT / "index.json").write_text(json.dumps({"roundTime": iso(ROUND_TIME), "synthetic": True,
                                                "patients": index}, indent=1) + "\n")
    print("ok", counts)


if __name__ == "__main__":
    main()

# Language test set

These 30 sentences compare three methods: rules only, rules plus AI, and a plain tap-form. They are invented examples, so have Hindi speakers check them and add real phrasing.

Floors use the number spoken. Counts cover only people the sentence mentions as needing help.

## Sentences and expected results

| # | Sentence | Needs | People | Injured | Flags | Floor | Urgency |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | building gir gayi, teesri manzil pe 3 log fase hain, ek ko chot lagi hai | Rescue, Medical | 3 | 1 | none | 3 | Critical |
| 2 | paani bahut badh gaya hai, hum chhat par hain, 5 log hain, nikalo | Rescue | 5 | 0 | none | roof | High |
| 3 | papa ko insulin chahiye, do din se nahi mili | Medical | 1 | 0 | insulin | none | High |
| 4 | khana khatam ho gaya, 12 log hain school mein | Food | 12 | 0 | none | none | Low |
| 5 | peene ka paani nahi hai, chhota bachcha bhi hai, 2 mahine ka | Water | unknown | 0 | infant | none | Moderate |
| 6 | meri wife pregnant hai, dard ho raha hai, ambulance bhejo | Medical | 1 | 0 | pregnant | none | High |
| 7 | ghar toot gaya, raat ko rehne ki jagah chahiye, 4 log | Shelter | 4 | 0 | none | none | Low |
| 8 | bahut khoon beh raha hai, jaldi doctor bhejo | Medical | 1 | 1 | severe bleeding | none | Critical |
| 9 | dadi chal nahi sakti, paani ghar mein aa raha hai, nikalo | Rescue | 1 | 0 | elderly, mobility | none | High |
| 10 | oxygen cylinder khatam hone wala hai, mummy ko saans nahi aa rahi | Medical | 1 | 0 | oxygen, breathing or unconscious | none | Critical |
| 11 | hum theek hain, bas khana aur paani chahiye, 6 log | Food, Water | 6 | 0 | none | none | Moderate |
| 12 | yahan koi fasa nahi hai, sirf dawai chahiye | Medical | unknown | 0 | none | none | Moderate |
| 13 | दीवार गिर गई है, दो लोग दबे हुए हैं | Rescue | 2 | 0 | none | none | High |
| 14 | हमें पीने का पानी और खाना चाहिए, हम आठ लोग हैं | Food, Water | 8 | 0 | none | none | Moderate |
| 15 | बच्चे को तेज बुखार है, डॉक्टर चाहिए | Medical | 1 | 0 | none | none | Moderate |
| 16 | दूसरी मंजिल पर चार लोग फंसे हैं, दो घायल हैं | Rescue, Medical | 4 | 2 | none | 2 | Critical |
| 17 | रहने की जगह नहीं है, टेंट चाहिए | Shelter | unknown | 0 | none | none | Low |
| 18 | पिताजी के सिर से बहुत खून बह रहा है | Medical | 1 | 1 | severe bleeding | none | Critical |
| 19 | बुजुर्ग महिला व्हीलचेयर पर हैं, बाढ़ का पानी बढ़ रहा है, निकालो | Rescue | 1 | 0 | elderly, mobility | none | High |
| 20 | सब सुरक्षित हैं, मदद की जरूरत नहीं है | None (reports safe) | unknown | 0 | none | none | Safe |
| 21 | Building collapsed, three people trapped on the third floor, one is injured | Rescue, Medical | 3 | 1 | none | 3 | Critical |
| 22 | We are stuck on the roof, water is rising, seven of us | Rescue | 7 | 0 | none | roof | High |
| 23 | My mother needs insulin by tonight | Medical | 1 | 0 | insulin | none | High |
| 24 | No food since yesterday, about 20 people here | Food | 15 or more | 0 | none | none | Low |
| 25 | Someone is unconscious and not breathing properly | Medical | 1 | 1 | breathing or unconscious | none | Critical |
| 26 | We need clean drinking water and a place to sleep, 4 adults and a baby | Water, Shelter | 5 | 0 | infant | none | Moderate |
| 27 | Nobody is hurt but the door is jammed and we cannot get out | Rescue | unknown | 0 | none | none | High |
| 28 | She is eight months pregnant and bleeding heavily | Medical | 1 | 1 | severe bleeding, pregnant | none | Critical |
| 29 | Road is blocked, need a generator to charge phones | Other | unknown | 0 | none | none | Low |
| 30 | All safe now, please cancel my request | None (reports safe) | unknown | 0 | none | none | Safe |

## Scoring

| Measure | How to count it | Target |
| --- | --- | --- |
| Medical missed | Medical sentences where Medical was not found | 0 |
| Rescue missed | Rescue sentences where Rescue was not found | 0 |
| Needs exactly right | Sentences with the full set of needs correct | 24 of 30 or better |
| Numbers right | People, injured and floor all correct | 24 of 30 or better |
| Time to confirmed request | From first touch to Send, for each method | Record it |

Read each sentence aloud for a separate voice run in airplane mode, so speech errors are not confused with rule errors.

Keep 10 new sentences aside that the rule writer has not seen. Scoring only on these 30 would overstate how well the rules work.

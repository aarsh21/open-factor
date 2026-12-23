# Calorie goals

Someone who logs food can have a daily goal worked out from a few answers, in the first run or later from **Food → Set a goal**. It is optional, everything stays on the phone, and **Type my own** takes a number from anywhere else. The code is in [`CalorieGoal.kt`](../../openfactor/core/src/main/kotlin/org/openfactor/app/features/goals/CalorieGoal.kt).

## What is asked

| Question | Used for |
| --- | --- |
| Lose weight, stay as I am or gain weight | What is added or taken off |
| Weight, height, age, and woman, man or other | Energy at rest |
| Daily steps, 8,000 to begin with | Walking |
| The rest of the day: mostly sitting, on my feet or heavy work | Everything else apart from workouts |
| A weight to aim for and a pace | How much is added or taken off, and the date |

Workouts come from the days picked for training, so they are not asked again. Steps and workouts are counted on their own, which is why the last question is about *the rest of the day*: a desk job with 12,000 steps is not "sedentary", and a shopkeeper with few steps is not either.

## How it adds up

Every part is rounded to 10 kcal and shown behind ⓘ on the plan page, so the sum can be checked by hand.

1. **At rest.** The Mifflin–St Jeor equation: `10 × kg + 6.25 × cm − 5 × age`, `+ 5` for a man, `− 161` for a woman, and half way between the two for *Other*, which the page with the sum says too. One of the three has to be chosen. It had no systematic error in a [community sample](https://pubmed.ncbi.nlm.nih.gov/23631843/), though single people differ from it.
2. **The rest of the day.** Resting energy times 0.3 for sitting, 0.45 for standing and 0.8 for heavy work. These are our own simplification of the example days in the [FAO/WHO/UNU report](https://www.fao.org/4/Y5686e/y5686e07.htm), with walking for its own sake and exercise taken out because they are counted below.
3. **Walking.** 0.5 kcal per kilogram and kilometre above rest, close to what is [measured on a track](https://pubmed.ncbi.nlm.nih.gov/15570150/) once rest is taken off. A step is taken as 0.414 of someone's height.
4. **Workouts.** 2.5 kcal per kilogram each, for about an hour of lifting with its rests ([Compendium of Physical Activities](https://pacompendium.com/conditioning-exercise), 3.5 MET less the one already counted at rest), spread over the week.
5. **The pace.** 7,700 kcal for each kilogram, spread over seven days. Real weight loss slows as a body gets lighter, so the goal is worked out again when the weight moves.

**Protein** is 1.6 g per kilogram for someone who trains ([meta-analysis](https://pubmed.ncbi.nlm.nih.gov/28698222/)), 1.2 g when losing weight without training and 1.0 g otherwise. Weight above a BMI of 25 is not counted.

## What it will not do

- **No goal under 18.** The app says that goals are for adults and sets none. If an age is put right later, a goal that was worked out before goes away; one that was typed stays.
- **No goal outside what the equations were made for:** weights from 30 to 300 kg, heights from 120 to 230 cm, and days up to 8,000 kcal. Someone beyond that is told, and none is set.
- **No goal below 1,200 kcal for a woman, 1,500 for a man or 1,350 for *Other* while losing weight**, the low ends of the [2013 obesity guideline's](https://pmc.ncbi.nlm.nih.gov/articles/PMC5819889/table/T4) ranges. A pace that would need less is not offered. For a very small body that uses less than that anyway, staying the same weight can still come out lower, but never under 1,200. Where that lowest goal would make someone gain faster than the pace says, no pace or date is offered.
- **No pace above about 1% of body weight a week**, and none above 1 kg or 2 lb, the [usual clinical advice](https://webarchive.library.unt.edu/eot2008/20080917154700/http:/www.nhlbi.nih.gov/guidelines/obesity/e_txtbk/txgd/4311.htm). Gaining begins at 0.25 kg a week. [Advice for lifters](https://pmc.ncbi.nlm.nih.gov/articles/PMC6680710) is 0.25 to 0.5% of body weight a week; 0.5 kg is also offered from about 67 kg, which is up to 0.75%, and more of that will be fat. That second pace is our choice, not the review's.
- **No target below a BMI of 18.5**, whether losing or gaining, rounded up to the next whole kilogram or pound. Someone already below it who wants to lose is told that this belongs with a doctor, and gets a goal that keeps their weight. Gaining then aims for at least a healthy weight.
- **No goal for pregnancy, breastfeeding or illness.** The page with the sum says to use the number a doctor or dietitian gave.

It is an estimate. Two people with the same answers can differ by a tenth or more, and what the scale does over a few weeks is better evidence than any equation.

## Later

The answers are kept beside the goal. While losing or gaining, when the newest weight is 2 kg or more from the one the goal was made for, or the target is reached, the food page shows one line, **Update goal for 69.5 kg**. Nothing changes until it is touched, and Undo brings the old goal back. A goal someone typed is theirs and is never touched, whether it is calories, protein, carbs or fat.

Someone who wants to stay the same weight is not asked. A goal that rose with the weight would feed the change instead of the wish; **Work it out for me** is there when they want a new one.

Workouts are counted when the last goal counted them, or when a workout or template has been saved.

The steps goal is a dashed line on the steps chart. Steps actually walked do not change the day's calories.

Goals, answers and the steps goal are in a [complete backup](DATA-PORTABILITY.md). They are not shared with Health Connect, a sync server or an AI provider.

## A goal for each

**Settings → Food goals** has calories, protein, carbs and fat. Each can be set, changed or emptied without the others, and **Undo** brings the old ones back. *None* means there is no goal; zero cannot be one. Grams can be 10 to 500 for protein, 5 to 1,000 for carbs and 5 to 500 for fat, which only keeps out slips of the finger. The app does not check that the four add up, and it works out carbs and fat for nobody.

Setting protein, carbs or fat leaves a worked-out calorie goal as it is, and it goes on following the weight. Protein then stays at the typed number. The food page shows each goal beside what was eaten.

## A number of your own

Tap the calories on the plan page, or the pencil beside them, and type a number from 1,200 to 8,000. Under the lowest number the app would plan for you, it says to ask a doctor or dietitian first. The slope and the date then follow from your number: a day that is 330 kcal under what you use is about 0.3 kg a week. If it goes the other way from what you chose, or faster than the app would plan, no date is shown. Protein stays as it was worked out. Choosing a pace goes back to the app's number. A number you typed is saved as yours, so it does not change with your weight.

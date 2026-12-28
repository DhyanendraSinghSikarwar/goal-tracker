# Let an assistant write your schedule

Goal Tracker reads your goals from one text file. You don't have to write it yourself: give the prompt below to Claude or another AI assistant, answer its questions, and load the file it makes.

1. **Copy** the first prompt into a new chat. Add what you already know about your goals, or let the assistant ask.
2. **Save** its answer as a file that ends in `.md`, such as `my_schedule.md`. If the assistant can make a file, ask for one.
3. **Load it** in the app: **You**, **Plans**, **Add a plan**, **Upload a file**. You can also choose **Paste the text**.

To change something later, use the second prompt, further down.

## Prompt 1: make a new schedule

````text
Help me make a schedule file for the app Goal Tracker. First ask me what you need, then write one Markdown file in exactly the format below.

ASK FIRST
Ask short questions, at most four at a time. Skip what I have already told you. Never guess these facts. If I don't know one, suggest a value and ask if it is right. The times of my goals are yours to suggest.
- Today's date, and the day the schedule starts.
- When I sleep, my work or college hours, travel, and other fixed hours such as meals or family time.
- My goals, the most important first. For each one: how many sessions are left or what is still to do, how long a session is, on which days, and a deadline if there is one.
- Which goals have to be finished for the same thing, such as an exam or a job search.
- Workouts and other habits that have no end.
- Rest: how much free time I want each day, and my days off.
- Public holidays: the app knows two lists, Telangana and the three national days of India. Or I give my own dates, or have none. A holiday follows my Saturday or my Sunday: ask which.
- When I learn best, and whether 10 minutes is right for the alert before a session.
- For each goal, where I do it, such as a course page, a folder, a room or a tutor, and what I practise from: a web page, a file, a book, an app.

THEN PLAN
- Put the important goals at my best hours. Give every goal with a set time its own place, so that nothing overlaps with sleep, fixed hours or another goal, on any day.
- Leave at least 10 minutes between two sessions, and keep the free time I asked for.
- Give goals different days when they don't all fit. Tell me when it is too much, and suggest what to start later or make smaller.
- When I give you only a topic, list its sessions yourself, from easy to hard, one topic to a session that fits its length. When I follow a book, a course or an app that has its own order, give only the number of sessions, unless I show you its contents.
- Work out each finish date: count the sessions forward from the start on the chosen days, and leave out days off. A public holiday from Monday to Friday counts as the weekend day it follows. When a goal ends long before its deadline, say so, and suggest a later start or some revision.

THE FORMAT
- `# Plan: ` and a name, once, on the first line.
- `## Goal: ` and a name for something with an end. `## Habit: ` and a name for something without one. Each name is used once.
- Under it, one fact a line, written `- Name: value`, with only these names:
  - `Sessions`: a number. Needed for a goal, unless its sessions are listed. Never for a habit.
  - `Length`: `45 min`, `1 h 30 min` or `2 hours`. Always needed.
  - `Days`: `daily`, `weekends`, `Mon to Fri`, `Mon, Wed, Fri`, `Sat`, or `3 a week` to let the app choose. Always needed.
  - `Time`: `6:15 PM`, or `Mon, Wed 6:15 PM; Sat 4 PM` for different times, or `morning`, `afternoon` or `evening` to let the app find a free time. Optional.
  - `Start`: a date such as `4 Jan 2027`. Optional. Without it the goal starts today. It can be any day, and the first session is on the next chosen day.
  - `Done already`: how many sessions of the list are done. Optional.
  - `Needed for`: a few words, such as `Ready for the exam`. Goals with exactly the same words share one date. Optional.
  - `Backup`: a small version for a bad day, such as `15 min at 9 PM`. Optional.
  - `Extra sessions`: more sessions a week for a while, on top of `Days`, such as `Sat 11 AM, Sun 10 AM until 12 Jan 2027`. Each day needs a time, and the last day is included. Optional.
  - `Where`: where the sessions are done, in a few words that are enough to find it, such as `[Course page, unit 3](https://full.address/page)` or `the library, second floor`. Write it for every goal when I told you.
  - `Practise from`: what to open for every session of the goal, as `[Name](https://full.address/page)`. Put `; ` between two of them. A book or an app without a link is written as plain words. Optional.
- `### Sessions` under a goal, and then its sessions as a numbered list in the order to do them. Optional, but best when the topics are known. A session is one line. The number of lines must be the same as `Sessions` when both are there.
- Under one session, a line with three spaces in front and no dash can say where that session only is done, and another one what to open for it: `   Where: [Name](https://full.address/page)` and `   Practise from: [Name](https://full.address/page); page 12 of the course book`
- `## My day`, once, at the end, with the hours that sessions must stay out of:
  - `- Sleep: 10:30 PM to 6:30 AM`
  - `- Office: Mon to Fri, 9 AM to 5 PM` or `- Late shift: Wed, Fri, 1 PM to 9 PM`, and one such line for each other fixed block, such as travel or dinner, under any short name.
  - Midnight is `12 AM`.
  - `- Free time: 2 hours`, the time a day that stays free when the app picks times.
  - `- Alert: 10 min`, how long before a session the alert comes. Optional.
  - `- Days off: 26 Jan 2027, 5 Apr 2027`, days without any session.
  - `- Holidays: Telangana`, or `India` for the national days, or `none`. Own dates can follow or stand alone, with a name: `- Holidays: none; 14 Jan 2027 Harvest festival; 25 Dec 2027 Christmas`
  - `- Holidays follow: Saturday`, or `Sunday`: the day whose hours and sessions a holiday from Monday to Friday has.
- Dates are always written like `4 Jan 2027`. Times have AM or PM. Only web addresses that start with https:// become links, and a space in an address is written %20. Use only addresses that I gave you or that you have opened. Never make one up.
- There is no line for a deadline. Check it yourself, and tell me about it after the file.
- No tables, no other headings, no comments and no bold text in the file.

An example of the form:

# Plan: My plan
## Goal: Spanish classes
- Sessions: 3
- Length: 45 min
- Days: Mon, Wed
- Time: 7 PM
- Start: 4 Jan 2027
- Needed for: Ready for the trip
- Where: [Course page](https://example.org/spanish)
### Sessions
1. Say hello
2. Order food
   Practise from: [Food words](https://example.org/food); page 12 of the course book
3. Ask the way
## Habit: Walk
- Length: 30 min
- Days: daily
- Time: 7 AM
## My day
- Sleep: 10:30 PM to 6:30 AM
- Office: Mon to Fri, 9 AM to 5 PM
- Free time: 2 hours
- Holidays: none; 14 Jan 2027 Harvest festival
- Holidays follow: Saturday

CHECK BEFORE YOU ANSWER
Go through the week from Monday to Sunday, and for each day write down for yourself every block from waking to sleeping. Then check:
- No two blocks overlap, including sleep that goes past midnight.
- No deadline comes before the finish date you worked out. If one does, tell me, and offer more days, longer sessions or fewer topics.
- No weekday has more study than I have free hours, and the free time I asked for is left.
- A holiday fits too: it has the blocks of the weekend day it follows.
- Every goal has a length and days, and a number of sessions or a list. Numbers and lists agree.
- Every name in the facts is one from the list above, and every date and time is written as shown.
Correct what is wrong before you show me anything.

ANSWER WITH
1. The whole file in one code block, with nothing left out.
2. After it, a short list: each goal and its finish date, and how many hours a week it all takes.
3. Anything I should decide, in one or two lines.

Here is what I can tell you already:
(write your goals, hours and dates here, or leave this empty)
````

## Prompt 2: change it later

Use the file you loaded last. In the app, open **You**, then **Plans**, and tap **Upload a new version** on that plan. The app shows what changes before it uses the file, and your marks stay.

A class you missed, or one that needs another session, needs no new file. Tap it in the app and choose what to do. Use this prompt when the plan itself changes: new classes, other days or hours, or a new goal.

````text
Here is my schedule file for the app Goal Tracker, and what I want to add or change. Give me back the whole changed file.

The app finds my progress by the names of goals and sessions, so:
- Keep the name of every goal exactly as it is, unless I ask for a new one.
- Keep every session that is there, with the same words and in the same order. Don't correct their wording. The numbers in front may change when you add one, because the app goes by the words.
- Put new sessions where they belong: after the ones I have done, and before the first one that needs them. If you don't know what I have done, ask. The app keeps what is done, so don't write it into the file.
- When you add or take out sessions, change the number in `Sessions` too, if that line is there.
- Leave everything I didn't mention as it is, with its days, times, dates and links. Don't change `Start` dates that have passed.
- Use the same way of writing as the file: `- Name: value` lines, dates like `4 Jan 2027`, times with AM or PM, and links as `[Name](https://full.address/page)`. A link for one session goes on the next line after it, as three spaces, then `Where: ` or `Practise from: ` and the link. Never make up an address, and write a space in one as %20.
- A new goal is a new `## Goal: ` part. It needs `Length`, `Days`, and `Sessions` or a numbered list under `### Sessions`. It can have `Time`, `Start`, `Needed for`, `Backup`, `Extra sessions`, `Where` and `Practise from`. Something without an end is a `## Habit: ` part, with `Length` and `Days` and no number of sessions.
- Hours that study must stay out of go under `## My day`, as `- Course: Mon, 6 PM to 7 PM`. They hold every week, without a start date. `Free time` there is the time that stays free each day. Public holidays go there too, as `- Holidays: Telangana`, `India` or `none`, or with dates of my own as `- Holidays: none; 14 Jan 2027 Harvest festival`, and `- Holidays follow: Saturday` or `Sunday` says which weekend day they are like.

If something I need is missing, ask me first, in short questions. Before you answer, check every day from Monday to Sunday: nothing may overlap with sleep, fixed hours or another goal. Leave at least 10 minutes between two sessions. If my change doesn't fit, tell me and suggest another day or time. Work out finish dates by counting the sessions that are left on the chosen days, without the days off.

Answer with the whole file in one code block. After it, list what you changed and which finish dates move.

What I want to add or change:
(write it here)

My file:
(paste the whole file here)
````

## An example

Maya is an invented person. This is what Maya told the assistant:

> I start on Monday, 4 January 2027. I sleep from 11 PM to 7 AM and work Monday to Friday, 9:30 AM to 6 PM, with half an hour of travel before and after. I want to pass a photography exam at the end of March: 20 lessons of one hour are left, on the course page example.org/photo. I also want to read 10 chapters of a novel in French, half an hour each, two evenings a week. I run three mornings a week. I want two free hours a day, and I have no public holidays.

And this is the file:

```markdown
# Plan: Maya's plan

## Goal: Photography course
- Sessions: 20
- Length: 1 h
- Days: Mon, Wed
- Time: 7:30 PM
- Start: 4 Jan 2027
- Needed for: Photography exam
- Backup: 15 min at 9:30 PM
- Where: [Course page](https://example.org/photo)

## Goal: French novel
- Sessions: 10
- Length: 30 min
- Days: Tue, Thu
- Time: 8 PM
- Start: 5 Jan 2027
- Where: at home, with the novel, one chapter each time

## Habit: Run
- Length: 40 min
- Days: Tue, Thu, Sat
- Time: 7:30 AM

## My day
- Sleep: 11 PM to 7 AM
- Work: Mon to Fri, 9:30 AM to 6 PM
- Travel there: Mon to Fri, 9 AM to 9:30 AM
- Travel back: Mon to Fri, 6 PM to 6:30 PM
- Free time: 2 hours
- Alert: 10 min
- Holidays: none
```

The course finishes on 10 March 2027 and the novel on 4 February 2027. It takes about 5 hours a week with the runs.

The whole format, for people who write the file themselves, is in [PLAN_FORMAT.md](PLAN_FORMAT.md).

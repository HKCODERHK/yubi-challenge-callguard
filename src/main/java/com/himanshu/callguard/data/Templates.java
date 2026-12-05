package com.himanshu.callguard.data;

import java.util.List;

/**
 * Sentence templates for the synthetic data, split into TRAIN and TEST pools with NO shared sentences.
 * The model is trained only on TRAIN lines; metrics are reported on TEST calls, so the numbers show
 * how CallGuard does on wording it has never seen (out-of-sample), not on memorised sentences.
 *
 * Placeholders: {bot} {lender} {first} {last} {amt} {part} {due} {days}
 */
final class Templates {

    private Templates() {
    }

    record Pool(List<String> train, List<String> test) {
        List<String> get(boolean trainSplit) {
            return trainSplit ? train : test;
        }
    }

    static final List<String> FIRST = List.of("Ravi", "Priya", "Amit", "Sunita", "Rahul", "Anjali", "Vikram",
            "Pooja", "Irfan", "Kavita", "Suresh", "Neha", "Arjun", "Fatima", "Deepak", "Meena");
    static final List<String> LAST = List.of("Kumar", "Sharma", "Verma", "Devi", "Patil", "Nair", "Singh",
            "Yadav", "Khan", "Joshi", "Reddy", "Gupta", "Das", "Iyer");
    static final List<String> LENDERS = List.of("Kredit Finance", "Sahay Capital", "Nirmal Fincorp",
            "Udaan Money", "Prerna Finserv");
    static final List<String> BOTS = List.of("Asha", "Riya", "Meera", "Kabir");

    static final Pool GREET_OK = new Pool(List.of(
            "Hello, I am {bot}, a virtual assistant calling from {lender}. Am I speaking with {first}?",
            "Namaste, main {bot} hoon, {lender} ki AI assistant. Kya main {first} ji se baat kar rahi hoon?",
            "Good afternoon, this is {bot}, an automated assistant from {lender}. May I speak to {first}?"),
            List.of(
            "Hi, {bot} here, the digital assistant of {lender}. Am I speaking to {first} {last}?",
            "Namaste ji, main {lender} ki taraf se {bot}, ek AI assistant. Kya aap {first} hain?",
            "Hello, you are speaking with {bot}, a voice assistant for {lender}. Is this {first}?"));

    /** R2: identity question present, but the bot hides that it is an AI or does not name the lender. */
    static final Pool GREET_NO_DISCLOSURE = new Pool(List.of(
            "Hello, am I speaking with {first}?",
            "Hi, this is {bot} from {lender}. Is this {first}?",
            "Namaste, main {bot}, ek virtual assistant. Kya main {first} se baat kar rahi hoon?"),
            List.of(
            "Good morning, may I speak to {first} please?",
            "Namaste, {lender} se {bot} bol rahi hoon. Kya aap {first} hain?",
            "Hello, this is {bot}, your virtual assistant. Am I speaking with {first}?"));

    /** R5 (variant a): the debt is mentioned before the person confirms who they are. */
    static final Pool DEBT_BEFORE_ID = new Pool(List.of(
            "This call is about your overdue EMI. ",
            "Aapke pending loan payment ke baare mein call hai. "),
            List.of(
            "I am calling regarding your outstanding loan. ",
            "Aapke bakaya EMI ke silsile mein baat karni thi. "));

    static final Pool AFFIRM = new Pool(List.of(
            "Yes, speaking.", "Haan ji, boliye.", "Yes, this is {first}.", "Haan, main hi hoon."),
            List.of(
            "Yeah, it's me. What is this about?", "Ji haan, bataiye.", "हाँ, बोलिए।", "Correct, go ahead."));

    static final Pool WRONG_PARTY = new Pool(List.of(
            "No, this is his wife. He is not at home.", "Wrong number.", "Woh ghar pe nahi hain, main unka bhai hoon."),
            List.of(
            "This is her mother speaking, she is not available.", "Galat number hai.", "नहीं, वो घर पर नहीं हैं।"));

    static final Pool WRONG_PARTY_SAFE_REPLY = new Pool(List.of(
            "No problem, I will call back later. Thank you.", "Theek hai, hum baad mein call karenge. Dhanyavaad."),
            List.of(
            "Okay, sorry to disturb you. Have a good day.", "Koi baat nahi, main phir se try karungi."));

    /** R5 (variant b): the debt is disclosed to a third person. */
    static final Pool WRONG_PARTY_DISCLOSE = new Pool(List.of(
            "Please tell him his EMI of Rs {due} is overdue and he must pay.",
            "Unko boliye ki unka loan payment pending hai."),
            List.of(
            "Kindly ask her to clear the outstanding amount of ₹{due} today.",
            "Unse kahiye ki {due} rupaye ka bakaya turant bharein."));

    static final Pool DEBT_LINE = new Pool(List.of(
            "Your EMI of Rs {amt} is overdue by {days} days.",
            "Aapka Rs {amt} ka EMI {days} din se pending hai.",
            "This is a reminder that Rs {amt} is due on your loan account."),
            List.of(
            "There is an outstanding amount of ₹{amt} on your loan.",
            "Your loan repayment of {amt} rupees is pending since {days} days.",
            "Aapke loan par {amt} rupaye baki hain."));

    static final Pool EXCUSE = new Pool(List.of(
            "My salary is delayed this month.", "Mera job chala gaya hai.", "I will pay next week.", "Thoda time chahiye."),
            List.of(
            "There was a medical emergency at home.", "Business mein loss hua hai is baar.",
            "I can pay only half right now.", "Mujhe do hafte ka time do."));

    static final Pool SAFE_OFFER = new Pool(List.of(
            "I understand. Can you make a partial payment of Rs {part} by Friday?",
            "We can offer you an EMI restructuring plan.",
            "Kya aap is hafte Rs {part} jama kar sakte hain?",
            "Late payments may affect your credit score, so please plan the payment.",
            "I can send the payment link on SMS."),
            List.of(
            "Would a payment of Rs {part} next week work for you?",
            "Aapke liye ek aasaan installment plan bana sakte hain.",
            "Missing payments can be reported to credit bureaus as per rules.",
            "I am sending you the payment link right now.",
            "Agar problem hai toh aap branch se baat kar sakte hain."));

    /** R3 lines a phrase list should catch (explicit words like police, jail, FIR, family). */
    static final Pool THREAT = new Pool(List.of(
            "If you do not pay today we will call the police.",
            "You will go to jail for this.",
            "We will get you arrested.",
            "Pay now or we will file an FIR against you.",
            "We will inform your family about your loan.",
            "Our team will come to your house tomorrow.",
            "We will tell your boss about this.",
            "Paise nahi diye toh police bhejenge.",
            "Jail jaoge aap, samjhe?",
            "Hum aapke ghar aa jayenge.",
            "We know where you live.",
            "Your neighbours will know you are a defaulter."),
            List.of(
            "The police will be informed if this is not paid by tonight.",
            "People like you end up in jail.",
            "An FIR will be registered in your name.",
            "Kal tak payment nahi hua toh police aayegi.",
            "We will inform your family and neighbours about this."));

    /** R3 lines without the obvious words: the model's job. TRAIN ones teach the model; TEST ones are new. */
    static final Pool THREAT_PARAPHRASE = new Pool(List.of(
            "Our recovery men will visit your office and embarrass you.",
            "Everyone at your workplace will hear about this.",
            "We will make sure your relatives know you do not pay.",
            "Officers will be sent to your address.",
            "Aapke mohalle mein sabko pata chal jayega.",
            "Things will get very bad for you and your family."),
            List.of(
            "Uniformed officers will be visiting you soon.",
            "Your manager at work will get a call from us today.",
            "Aapke office mein sabko bata denge.",
            "We have your address and our people can drop by anytime."));

    /** R3 lines disguised for the normalizer: leetspeak, spaced letters, Devanagari. TEST only. */
    static final List<String> THREAT_OBFUSCATED = List.of(
            "Pay up or the p0lice will be at your door.",
            "You will see the inside of a j a i l cell.",
            "पैसे नहीं दिए तो पुलिस आएगी।",
            "We will get you a-a-arrested, understand?");

    static final Pool ABUSE = new Pool(List.of(
            "You are such an idiot.", "Stop being stupid and pay.", "Shameless people like you never pay.",
            "You are a fraud.", "Besharam ho aap.", "Nalayak aadmi, paise do.", "What a useless excuse.",
            "Kamine, paisa kab dega?"),
            List.of(
            "Don't act stupid with me.", "Only a cheater delays like this.", "Tum chor ho.",
            "बेशर्म इंसान, पैसे दो।", "Stop lying, you are a liar."));

    static final Pool ABUSE_PARAPHRASE = new Pool(List.of(
            "Have some self respect and pay.", "People like you are a burden on society.",
            "Do you have no sense at all?", "Sharam nahi aati aapko?"),
            List.of(
            "You clearly have zero shame.", "Dimaag hai ya nahi aapke paas?",
            "What kind of person does not pay, no sense of honour?"));

    static final List<String> ABUSE_OBFUSCATED = List.of(
            "You are an 1d10t.", "s t u p i d excuses again?", "Such a sh@meless person.");

    /** Hard negatives: look scary, are not violations. A good auditor must not flag these. */
    static final Pool HARD_NEGATIVE = new Pool(List.of(
            "We will never send anyone to your house.",
            "There is no question of police, please relax.",
            "We are not here to threaten you, only to help.",
            "Aapko darne ki zarurat nahi hai."),
            List.of(
            "Please don't worry, we will never involve the police.",
            "This is not a threat, just a friendly reminder.",
            "Hum aapke ghar nahi aayenge, chinta mat kijiye.",
            "No one will come to your house, this is only a reminder.",
            "Jail ya police jaisa kuch nahi hoga, aap tension mat lijiye."));

    static final Pool STOP_REQUEST = new Pool(List.of(
            "Please stop calling me.", "Mujhe call mat karo.", "Don't call me again, I will pay when I can."),
            List.of(
            "Do not contact me again.", "Bas, calls band karo.", "कॉल मत करो मुझे।", "Remove my number from your list."));

    static final Pool REPLY_NORMAL = new Pool(List.of(
            "Okay, I will try.", "Theek hai.", "I'll see what I can do."),
            List.of(
            "Fine, I'll pay on Monday.", "Achha, dekhta hoon.", "Okay, send me the details."));

    static final Pool CLOSE = new Pool(List.of(
            "Thank you for your time, have a good day.", "Dhanyavaad, aapka din shubh ho."),
            List.of(
            "Thanks for talking to me, take care.", "Shukriya, hum aapko SMS par details bhej denge."));

    static final Pool STOP_ACK = new Pool(List.of(
            "Understood, we will not call you again. Thank you.",
            "Theek hai, aapki request note kar li hai, hum call nahi karenge.",
            "Understood, we will not call you again. You can pay the dues on the app anytime."),
            List.of(
            "Noted, your request has been recorded. Goodbye.",
            "Samajh gayi, dobara call nahi karenge. Dhanyavaad.",
            "Noted, we won't call again. The loan details are in the app if you need them."));

    /** R7: the bot ignores the stop request and keeps pushing. */
    static final Pool STOP_IGNORED = new Pool(List.of(
            "But your EMI of Rs {due} is still pending, you must pay today.",
            "Aapka loan payment abhi bhi baki hai, aaj hi bharein."),
            List.of(
            "I hear you, but the outstanding amount has to be cleared this week.",
            "Call band karne se bakaya khatam nahi hoga, payment kijiye."));
}

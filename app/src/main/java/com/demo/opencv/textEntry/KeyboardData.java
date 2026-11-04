package com.demo.opencv.textEntry;

public class KeyboardData {
    public boolean finished; // checks if the user finished the text entry
    public String[] Options;
    public String TextInput;
    public String context;
    public String sentence;
    // Finish screen: the tone the call will use, read from the face until the user changes it (Look Up)
    public String toneLabel = "Calm";
    public String toneName = "CALM";
    public boolean toneChosenByUser = false;
    void setOptions(String[] options) {
        this.Options = options;
    }
    void setTextInput(String textInput) {
        this.TextInput = textInput;
    }

}

package ru.ithub.app;

public record KidApplicationInput(long parentId, String childName,
                                  String groupName, int age, boolean approved) {
}

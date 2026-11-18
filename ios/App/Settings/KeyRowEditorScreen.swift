import SwiftUI

/// The key row editor (mobile.md 5.5, 5.8): reorder, remove, add fixed keys or a text key,
/// restore the default. Each change is saved through `onSave`.
struct KeyRowEditorScreen: View {
    let onSave: ([KeyRowItem]) -> Void

    @State private var editor: KeyRowEditorModel
    @State private var addingText = false
    @State private var newText = ""
    @State private var textRefused = false

    init(items: [KeyRowItem], onSave: @escaping ([KeyRowItem]) -> Void) {
        self.onSave = onSave
        _editor = State(initialValue: KeyRowEditorModel(items: items))
    }

    var body: some View {
        List {
            Section {
                ForEach(Array(editor.items.enumerated()), id: \.offset) { _, item in
                    HStack(spacing: 12) {
                        Text(item.editorFace)
                            .font(.system(.body, design: .monospaced))
                            .foregroundStyle(AppPalette.chalk)
                            .frame(minWidth: 56, alignment: .leading)
                            .accessibilityHidden(true)
                        Text(item.editorName)
                            .foregroundStyle(AppPalette.chalkDim)
                    }
                    .accessibilityElement(children: .combine)
                    .appRow()
                }
                .onMove { source, destination in
                    change { $0.move(fromOffsets: source, toOffset: destination) }
                }
                .onDelete { offsets in
                    change { $0.remove(atOffsets: offsets) }
                }
            } footer: {
                Text("Drag to reorder, swipe to remove.")
            }
            Section {
                Menu {
                    ForEach(editor.addableKeys, id: \.self) { key in
                        Button(key.editorName) { change { $0.add(key) } }
                    }
                    Button("Text key…") {
                        newText = ""
                        addingText = true
                    }
                } label: {
                    Label("Add key", systemImage: "plus")
                }
                .appRow()
                Button("Restore the default row") {
                    change { $0.restoreDefault() }
                }
                .appRow()
            }
        }
        .appScreen()
        .navigationTitle("Key row")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            EditButton()
        }
        .alert("Text key", isPresented: $addingText) {
            TextField("Text", text: $newText)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .accessibilityLabel("Text the key types")
            Button("Add") {
                var next = editor
                if next.addText(newText) {
                    editor = next
                    onSave(next.items)
                } else {
                    textRefused = true
                }
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("Up to \(KeyRowEditorModel.maxTextLength) characters, typed as they are.")
        }
        .alert("That text cannot be a key", isPresented: $textRefused) {
            Button("OK", role: .cancel) {}
        } message: {
            Text("Use 1 to \(KeyRowEditorModel.maxTextLength) visible characters.")
        }
    }

    private func change(_ edit: (inout KeyRowEditorModel) -> Void) {
        var next = editor
        edit(&next)
        guard next != editor else { return }
        editor = next
        onSave(next.items)
    }
}

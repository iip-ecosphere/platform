import { Component, EventEmitter, Input, OnInit } from '@angular/core';
import { MatDialogRef } from '@angular/material/dialog';
import { ApiService } from 'src/app/services/api.service';
import { IvmlFormatterService } from 'src/app/components/services/ivml/ivml-formatter.service';
import {
  Resource, uiGroup, editorInput, configMetaContainer, ResourceAttribute,
  primitiveDataTypes, IvmlRecordValue, IvmlValue, UserFeedback,
  MT_metaRequired,
  MTK_enum
} from 'src/interfaces';
import { Utils, DataUtils } from 'src/app/services/utils.service';
import { SaveEvent } from './inputControls/subeditor-button/subeditor-button.component';

@Component({
  selector: 'app-editor',
  templateUrl: './editor.component.html',
  styleUrls: ['./editor.component.scss'],
  standalone: false
})
export class EditorComponent extends Utils implements OnInit {

  //type to generate subeditor for, null if this editor instance is not a subeditor
  @Input() type: editorInput | null = null;

  //for generating dropdown options of abstract type
  @Input() refinedTypes: ResourceAttribute[] | null = null;


  category: string = 'all';
  meta: Resource | undefined;
  /* backup needed for data recovery before re-filtering data
   for the next tab */
  metaBackup: Resource | undefined;
  selectedType: Resource | undefined;

  uiGroups: uiGroup[] = [];

  //showDropdown = true;
  showInputs = true;
  showRequiredMsg = false;
  variableName = '';
  updatedIndex: number = -1;
  ivmlType: string = "";
  feedback: string = "";
  requestFeedback: UserFeedback = {feedback: '', successful: false};
  topLevel: boolean = true;
  saveEvent: EventEmitter<SaveEvent> | null = null;

  constructor(private api: ApiService,
    public dialog: MatDialogRef<EditorComponent>,
    public ivmlFormatter: IvmlFormatterService) {
    super();
  }

  async ngOnInit() {
    if (this.refinedTypes) {
      this.meta = {
        idShort: 'meta',
        value: this.refinedTypes
      }
    } else if (!this.type) {
      await this.populateMeta();
    } else if (this.type.type) {
      if (!this.metaBackup || !this.metaBackup.value) {
        await this.populateMeta();
      }
      if (this.metaBackup && this.metaBackup.value) {
        let type = DataUtils.stripGenericType(this.type.type);
        this.selectedType = this.metaBackup.value.find(item => item.idShort === type);
        this.generateInputs()
      }
    }
    /*if (this.metaBackup && this.metaBackup.value) {
      let searchTerm = 'Field'
      for (const type of this.metaBackup.value) {
        const refined = DataUtils.getProperty(type.value, MT_metaRefines);
        if (refined && refined.value != '') {
          if (searchTerm === refined.value) {
            console.debug("TYPE " + type);
          }
        }
      }
    }*/
  }

  private async populateMeta() {
    this.meta = await this.api.getMeta();
    this.metaBackup = DataUtils.deepCopy(this.meta);
    this.meta = this.ivmlFormatter.filterMeta(this.metaBackup, this.category);
    // single item
    let newMetaValues = this.meta!.value;
    if (newMetaValues && newMetaValues.length == 1) {
      this.selectedType = newMetaValues[0];
      await this.generateInputs();
    }
  }

  /**
   * Returns the display title of the dialog.
   * 
   * @returns the display title
   */
  public getDisplayTitle() {
    let result = this.category;
    if (this.selectedType && this.selectedType.idShort) {
      result = this.selectedType.idShort;
    }
    return result;
  }

  public displayName(property: Resource | string) {
    let displayName = '';
    if (typeof (property) == 'string') {
      displayName = property;
    } else if (property.value) {
      displayName = property.value.find(
        item => item.idShort === 'name')?.value;
    }
    return displayName;
  }

  public async generateInputs() {
    const selectedType = this.selectedType as configMetaContainer;
    this.ivmlType = selectedType.idShort
    for (const val of selectedType.value) {
        let fieldType = DataUtils.getPropertyValue(val.value, "type");
        if (DataUtils.isIvmlRefTo(fieldType)) {
          fieldType = DataUtils.stripGenericType(DataUtils.isIvmlCollection(fieldType) ? DataUtils.stripGenericType(fieldType) : fieldType);
          await this.ivmlFormatter.getCacheType(fieldType);
        }
    }
    this.uiGroups = this.ivmlFormatter.calculateUiGroups(selectedType, this.type, this.meta, this.metaBackup);
  }

  public toggleOptional(uiGroup: uiGroup) {
    uiGroup.toggleOptional = !uiGroup.toggleOptional;
  }

  /**
   * Called when creating a new variable is requested from the editor.
   */
  public async create() {
    this.handleFeedback({feedback: '', successful: false});
    if (!this.validateRequiredInputs()) {
      return; // stops async function
    }

    let creationData: IvmlRecordValue = {};
    this.showInputs = false;
    this.transferUiGroups(this.uiGroups, creationData);
    let variableName = await this.ivmlFormatter.generateVariableName(this.ivmlType, creationData);
    if (primitiveDataTypes.includes(this.ivmlType)) {
      delete creationData["name"];
    }

    if (this.selectedType?.idShort == "Application") {
      this.requestFeedback = await this.ivmlFormatter.createApp(variableName, creationData);
    } else {
      this.requestFeedback = await this.ivmlFormatter.createVariable(variableName, creationData, this.ivmlType);
    }
    if (!this.isFeedbackSuccessful()) {
      this.showInputs = true;
    }
    this.handleFeedback(this.requestFeedback);
  }

  /**
   * Called to close the editor.
   */
  public close() {
    this.dialog.close();
  };

  /**
   * Called from the editor to save the entered values into type.value. This may be called in the top-level editor or a sub-level editor.
   */
  public async save() {
    this.handleFeedback({feedback: '', successful: false});
    if (!this.validateRequiredInputs()) {
      return; // stops async function
    }

    let complexType: IvmlRecordValue = {};
    this.showInputs = false;
    if (this.type) {
      this.transferUiGroups(this.uiGroups, complexType);
      if (!DataUtils.isEmpty(complexType)) {
        if (this.topLevel) {
          if (primitiveDataTypes.includes(this.ivmlType)) {
            delete complexType["name"];
            delete complexType["isConst"];
          }
          this.requestFeedback = await this.ivmlFormatter.setVariable(this.variableName, complexType, this.ivmlType);
          if (!this.isFeedbackSuccessful()) {
            this.showInputs = true;
          }
          this.handleFeedback(this.requestFeedback);
        } else if (this.saveEvent) {
          this.saveEvent.emit({ index: this.updatedIndex, idShort: this.type.name, value: complexType, multipleInputs: this.type.multipleInputs });
          this.dialog.close();
        }
      }
    }
  }

  /**
   * From subeditor via subeditor-button when dialog is being saved. If called, this is in the parent type/value.
   * 
   * @param event the event
   */
  public saveEventHandler(event: SaveEvent) {
    let prop; // sub-level editor comes from an existing property, shall exist
    if (this.type && this.type.value) {
      prop = DataUtils.getProperty(this.type?.value, event.idShort);
    } 

    if (!prop || !prop.value || prop.value === null) {
       prop = DataUtils.getEditorInputByName(this.uiGroups, event.idShort);
    }

    // Remove old value in case of single input field
    if (!event.multipleInputs) {
      prop.value = '';
    }

    let name = '';
    if (event.idShort) {
      if (event.index == -1) {
        name = event.idShort + ' ' + (prop.value?.length != null ? prop.value.length + 1 : '');
      } else {
        name = event.idShort + ' ' + (event.index + 1);
      }
      
    }

    let host;
    if (event.multipleInputs) {
      host = { value: [] };
    } else {
      host = prop;
      if (event.value && typeof event.value === 'object') {
        if (!host.value || typeof host.value !== 'object') {
          host.value = {};
        }
      }
    }
    let resultProp: any = {};
    for (let entry in event.value) {
      let src = event.value[entry];
      if ((entry !== 'semanticId') && (src.value === undefined || src.value === '')) continue; // If "semanticId" is not added, then the data does not exist
      if (src.value.hasOwnProperty("varValue") && src.value.varValue == "varValue") {
        name = src.value.name;
        src.value = src.value.idShort;
      } 
      if (host.value.hasOwnProperty(entry)) {
        host.value[entry] = src;
      } else {
        if (this.isArray(host.value)) {
          resultProp[entry] = src;
        } else {
          host.value[entry] = src;
        }
      }
    }

    if (event.multipleInputs && (prop.value === null || prop.value === '')) {
      prop.value = [];
    }

    if (event.multipleInputs && prop.metaTypeKind == MTK_enum) {
      prop.value.push({value : resultProp?.value?.value, 
                       name: resultProp?.name?.value ?? resultProp?.value?.value, 
                       _type: resultProp?.value?._type});
    } else if (event.multipleInputs) {
      let type = prop.type;
      if (this.type) {
        let uniGroup = DataUtils.getEditorInputByName(this.uiGroups, event.idShort);
        type = uniGroup?.type;
      } 
      
      prop.value.push({value : resultProp, 
                       name: resultProp?.name?.value || resultProp?.value?.value || name, 
                       _type: DataUtils.stripGenericType(type)});
    }

    removeOldValue(prop.value, event.index);
  }

  private handleFeedback(feedback: UserFeedback) {
    this.feedback = feedback.feedback;
  }

  /**
   * Transfers all inputs from uiGroups to result.
   * Calls {@link this.transferInputs}.
   * 
   * @param uiGroups the UI groups 
   * @param result the results object to be modified as a side effect
   */
  private transferUiGroups(uiGroups: uiGroup[], result: IvmlRecordValue) {
    for (let uiGroup of this.uiGroups) {
      this.transferInputs(uiGroup.inputs, result);
      this.transferInputs(uiGroup.optionalInputs, result);
      this.transferInputs(uiGroup.fullLineInputs, result);
      this.transferInputs(uiGroup.fullLineOptionalInputs, result);
    }
  }

  /**
   * Transfers the values in the given inputs into properties of result filtering out unchanged IVML default values.
   * Calls {@link this.getValue}.
   * 
   * @param inputs the editor inputs to process 
   * @param result the results object to be modified as a side effect
   */
  private transferInputs(inputs: editorInput[], result: IvmlRecordValue) {
    for (let input of inputs) {
      let tmp: any = null;
      if (input.meta) {
        tmp = this.getValue(input);
      } else if (primitiveDataTypes.includes(input.type)) { // was only in prepareCreation and only for uiGroup.inputs
        tmp = this.getValue(input);
      }
      if (tmp !== null && tmp !== undefined && tmp != input.defaultValue) { // don't write back IVML default values
        let val: IvmlValue = { value: tmp, _type: input.type };
        result[input.name] = val;
        //result[input.name] = tmp;
      }
    }
  }

  /**
   * Valicate the required fields for an input based on isRequired
   * @returns Boolean 
   */
  validateRequiredInputs(): boolean {
    let isValid = true;
  
    for (const group of this.uiGroups) {
      const allInputs = [
        ...group.inputs,
        ...group.optionalInputs,
        ...group.fullLineInputs,
        ...group.fullLineOptionalInputs
      ];
  
      for (const input of allInputs) {
        if (input.isRequired && !input.value) {
           isValid = false;
           this.showRequiredMsg = true;
        }
      }
    }
  
    return isValid;
  }

  /**
   * Check if the feedback is successful
   * @returns Boolean 
   */
  isFeedbackSuccessful(): boolean {
    return this.requestFeedback.successful;
  }

  /**
   * get the names for the different section in the component 
   * @param uiGroupIndex the UI group index
   * @returns the name of the section 
   */
  getSectionName(uiGroupIndex: number): string {
    if (uiGroupIndex == 0) {
      return "Advanced"
    } else if (uiGroupIndex == 1) {
      return "Expert"
    } else {
      return ""
    }
  }

  // Application inherited from the parent editor
  public applicationValue: any = null;

  public getApplicationValue(): any {
    // Nested editor: use the inherited application
    if (this.applicationValue !== null) {
      return this.applicationValue;
    }

    // Main editor: read the current application
    return DataUtils.getEditorInputByName(
      this.uiGroups,
      'application'
    )?.value ?? null;
  }
  
}

function removeOldValue(value: any[],  index: number) {
  if (index !== -1) {
    const lastIndex = value.length -1;
    value[index] = value[lastIndex];
    value.splice(lastIndex, 1);
  }
}

